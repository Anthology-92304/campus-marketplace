package campus.gift;

import static campus.gift.Api.*;
import static campus.gift.GiftController.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class ClaimController {

  final GiftDb db;

  ClaimController(GiftDb db) {
    this.db = db;
  }

  record Claim(@Positive long listingId, @Size(max = 150) String reason) {}

  @PostMapping("/claims")
  Object submit(@RequestBody @Valid Claim claim) {
    var received = LocalDateTime.now(GiftDb.ZONE).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    long id = claim.listingId();
    return db.write("claim/" + id, claim, actor -> {
      var gift = lock(db, id);
      long seller = (long) gift.get("sellerId");
      require(actor != seller, 403, "不能领取自己发布的物品");
      require(
        db.count("select count(*)" + JOIN + "where g.listing_id=? and " + OPEN, id) == 1,
        409,
        "已停止申请"
      );
      require(
        db.count("select count(*) from claim_application where listing_id=? and applicant_id=?", id, actor) ==
        0,
        409,
        "同一赠品只能申请一次"
      );
      long application = db.insert(
        "insert into claim_application(listing_id,applicant_id,reason,submit_time) values(?,?,?,?)",
        id,
        actor,
        claim.reason(),
        received
      );
      db.notify(seller, id, "《" + gift.get("name") + "》收到新的领取申请");
      return db.one(
        "select application_id,submit_time,status from claim_application where application_id=?",
        application
      );
    });
  }

  @GetMapping("/claims/mine")
  Object mine(
    @RequestParam(defaultValue = "") String status,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    return db.page(
      "select c.*,i.name,i.images,h.handover_id" +
      JOIN +
      "join claim_application c on c.listing_id=g.listing_id left join gift_handover h on h.application_id=c.application_id " +
      "where c.applicant_id=? and (?='' or c.status=?) order by c.submit_time desc,c.application_id desc",
      page,
      size,
      db.user(),
      status,
      status
    );
  }

  @PostMapping("/claims/{id}/withdraw")
  Object withdraw(@PathVariable long id) {
    return db.write("withdraw/" + id, id, actor -> {
      var c = db.one("select listing_id,applicant_id from claim_application where application_id=?", id);
      require(c.get("applicantId").equals(actor), 403, "只能撤回自己的申请");
      lock(db, (long) c.get("listingId"));
      require(
        db.sql.update(
          "update claim_application set status='已撤回' where application_id=? and status='待处理'",
          id
        ) ==
        1,
        409,
        "该申请已处理，获选后请进入交接页面"
      );
      return Map.of("applicationId", id, "status", "已撤回");
    });
  }

  @GetMapping("/gifts/{id}/claims")
  Object queue(
    @PathVariable long id,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    require(
      db.count("select count(*)" + JOIN + "where g.listing_id=? and i.seller_id=?", id, db.user()) == 1,
      403,
      "仅赠送者可查看"
    );
    return db.page(
      "select c.application_id,c.listing_id,g.gift_status,c.reason,c.submit_time,c.status,a.nickname,a.eligible " +
      "from claim_application c join gift_listing g on g.listing_id=c.listing_id " +
      "join gift_account a on a.id=c.applicant_id where c.listing_id=? " +
      "order by c.submit_time,c.application_id",
      page,
      size,
      id
    );
  }

  private Long firstEligible(long id, boolean refreshDisplay) {
    // Recheck people in FIFO order even when a previous restriction has just expired.
    if (db.campus!=null) {
      for (long uid : db.sql.queryForList("""
          select applicant_id from claim_application where listing_id=? and status='待处理'
          order by submit_time,application_id
          """,Long.class,id)) {
        var member=db.campus.member(uid);
        // Never acquire another account write lock after locking the listing.
        if (refreshDisplay) db.sync(member);
        if (member.eligible()) return uid;
      }
      return null;
    }
    var queue = db.sql.queryForList(
      "select c.applicant_id from claim_application c join gift_account a on a.id=c.applicant_id " +
      "where c.listing_id=? and c.status='待处理' and a.eligible=true order by c.submit_time,c.application_id limit 1",
      Long.class,
      id
    );
    return queue.isEmpty() ? null : queue.get(0);
  }

  private static class HeadMoved extends RuntimeException {}

  @PostMapping("/gifts/{id}/allocation")
  Object allocate(@PathVariable long id, @RequestBody(required = false) Map<String, Object> options) {
    db.request.setAttribute(GiftRequestLog.OPERATION, "allocate/" + id);
    require(options == null || options.isEmpty(), 400, "不能指定领取人");
    long owner = db.user();
    require(
      db.count("select count(*)" + JOIN + "where g.listing_id=? and i.seller_id=?", id, owner) == 1,
      403,
      "只能分配自己的赠品"
    );
    String operation = "allocate/" + id;
    db.checkWriteAccess(owner, operation, false);
    for (int attempt = 0; attempt < 4; attempt++) {
      // A lost response or an existing handover must not depend on the next person's identity service.
      // These reads only avoid unnecessary lookups. write() and select() recheck under lock.
      boolean existing = db.hasRequest(owner, operation) || !active(id).isEmpty();
      Long candidate = existing ? null : firstEligible(id, true);
      try {
        return db.tx.execute(tx -> {
          // Lock participants in the same order even when two users give to one another.
          if (candidate != null) {
            for (long uid : new TreeSet<>(List.of(owner, candidate))) db.one(
              "select id from gift_account where id=? for update",
              uid
            );
          }
          return db.write(operation, id, actor -> select(id, actor, candidate));
        });
      } catch (HeadMoved retry) {
        // Another request withdrew the candidate. Drop the old locks before retrying.
      }
    }
    throw new Failure(409, "队列已变化，请重新分配");
  }

  private List<Map<String, Object>> active(long id) {
    return db.rows(
      "select h.application_id,h.handover_id,'待交接' as gift_status from gift_handover h " +
      "join claim_application c on c.application_id=h.application_id where c.listing_id=? and h.status='待交接' and c.status='已获选'",
      id
    );
  }

  private Object select(long id, long actor, Long candidate) {
    var gift = lock(db, id);
    require(gift.get("sellerId").equals(actor), 403, "无权分配");
    var active = active(id);
    if (!active.isEmpty()) return active.get(0);
    require(
      db.count("select count(*)" + JOIN + "where g.listing_id=? and " + OPEN, id) == 1,
      409,
      "当前无法分配"
    );
    if (!Objects.equals(candidate, firstEligible(id, false))) throw new HeadMoved();
    require(candidate != null, 409, "暂无有效申请");
    long application = (long) db
      .one("select application_id from claim_application where listing_id=? and applicant_id=?", id, candidate)
      .get("applicationId");
    require(
      db.sql.update(
        "update claim_application set status='已获选' where application_id=? and status='待处理'",
        application
      ) ==
      1,
      409,
      "申请已变更"
    );
    long handover = db.insert("insert into gift_handover(application_id) values(?)", application);
    db.sql.update("update gift_listing set gift_status='待交接' where listing_id=?", id);
    db.notify(candidate, id, "《" + gift.get("name") + "》已获选，请联系赠送者");
    db.notify(actor, id, "《" + gift.get("name") + "》已确定领取人");
    return Map.of("applicationId", application, "handoverId", handover, "giftStatus", "待交接");
  }
}
