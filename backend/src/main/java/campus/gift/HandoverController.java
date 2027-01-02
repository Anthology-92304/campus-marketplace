package campus.gift;

import static campus.gift.Api.*;
import static campus.gift.GiftController.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/handovers")
class HandoverController {

  final GiftDb db;

  HandoverController(GiftDb db) {
    this.db = db;
  }

  static final String DETAILS =
    "select h.*,c.listing_id,c.applicant_id,i.name,i.item_id,i.images,i.seller_id," +
    "a.nickname as recipient,u.nickname as donor" +
    JOIN +
    "join claim_application c on c.listing_id=g.listing_id join gift_handover h on h.application_id=c.application_id " +
    "join gift_account a on a.id=c.applicant_id join gift_account u on u.id=i.seller_id ";

  @GetMapping
  Object list(
    @RequestParam(defaultValue = "") String status,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    long uid = db.user();
    return db.page(
      DETAILS +
      "where (c.applicant_id=? or i.seller_id=?) and (?='' or h.status=?) order by h.handover_id desc",
      page,
      size,
      uid,
      uid,
      status,
      status
    );
  }

  static Map<String, Object> participant(GiftDb db, long id, long actor, boolean write) {
    var h = db.one(DETAILS + "where h.handover_id=?", id);
    require(h.get("sellerId").equals(actor) || h.get("applicantId").equals(actor), 403, "仅限交接双方");
    if (write) {
      lock(db, (long) h.get("listingId"));
      h = db.one(DETAILS + "where h.handover_id=?", id);
    }
    return h;
  }

  @GetMapping("/{id}")
  Object detail(@PathVariable long id) {
    long actor = db.user();
    var h = participant(db, id, actor, false);
    boolean eligible = db.count("select count(*) from gift_account where id=? and eligible=true", actor) == 1;
    boolean active = eligible && "待交接".equals(h.get("status"));
    boolean confirm = active && "待确认".equals(h.get("appointmentStatus"))
      && !Objects.equals(h.get("proposerId"), actor) && h.get("meetingTime") != null
      && OffsetDateTime.parse((String) h.get("meetingTime")).isAfter(OffsetDateTime.now());
    h.put("actions", Map.of(
      "propose", active, "confirm", confirm, "cancel", active,
      "complete", active && h.get("sellerId").equals(actor),
      "chat", active || h.get("conversationId") != null,
      "sendMessage", active, "report", eligible
    ));
    return ok(h);
  }

  record Version(@NotNull @PositiveOrZero Integer planVersion) {}

  record Plan(
    @NotNull OffsetDateTime meetingTime,
    @NotBlank @Size(max = 120) String meetingPlace,
    @NotNull @PositiveOrZero Integer planVersion
  ) {}

  record Cancel(@Size(max = 500) String reason) {}

  private void notice(Map<String, Object> h, long actor, String message) {
    long other = (long) h.get(h.get("sellerId").equals(actor) ? "applicantId" : "sellerId");
    db.notify(other, (long) h.get("listingId"), "《" + h.get("name") + "》" + message);
  }

  private void checkPlan(Map<String, Object> h, int version) {
    require("待交接".equals(h.get("status")), 409, "交接已结束");
    if (!Objects.equals(h.get("planVersion"), version)) {
      throw new PlanConflict(h.get("planVersion"), h.get("appointmentStatus"));
    }
  }

  @PostMapping("/{id}/plans")
  Object propose(@PathVariable long id, @RequestBody @Valid Plan p) {
    return db.write("plan/" + id, p, actor -> {
      var h = participant(db, id, actor, true);
      checkPlan(h, p.planVersion());
      require(p.meetingTime().isAfter(OffsetDateTime.now()), 400, "请选择未来的预约时间");
      require(
        db.sql.update(
          "update gift_handover set arrangement_mode='平台预约',appointment_status='待确认'," +
          "proposer_id=?,meeting_time=?,meeting_place=?,plan_version=plan_version+1 " +
          "where handover_id=? and status='待交接' and plan_version=?",
          actor,
          p.meetingTime().atZoneSameInstant(GiftDb.ZONE).toLocalDateTime(),
          p.meetingPlace().strip(),
          id,
          p.planVersion()
        ) ==
        1,
        409,
        "预约已变化，请刷新"
      );
      notice(h, actor, "提出新的交接预约");
      return participant(db, id, actor, false);
    });
  }

  @PostMapping("/{id}/confirm")
  Object confirm(@PathVariable long id, @RequestBody @Valid Version v) {
    return db.write("confirm/" + id, v, actor -> {
      var h = participant(db, id, actor, true);
      checkPlan(h, v.planVersion());
      require(!Objects.equals(actor, h.get("proposerId")), 403, "请等待对方确认");
      require(
        db.sql.update(
          "update gift_handover set appointment_status='已确认' where handover_id=? " +
          "and status='待交接' and appointment_status='待确认' and plan_version=? and meeting_time>?",
          id,
          v.planVersion(),
          LocalDateTime.now(GiftDb.ZONE)
        ) ==
        1,
        409,
        "预约已过期或已处理"
      );
      notice(h, actor, "对方已确认预约");
      return participant(db, id, actor, false);
    });
  }

  @PostMapping("/{id}/cancel")
  Object cancel(@PathVariable long id, @RequestBody(required = false) @Valid Cancel c) {
    return finish(id, false, c == null ? null : c.reason());
  }

  @PostMapping("/{id}/complete")
  Object complete(@PathVariable long id) {
    return finish(id, true, null);
  }

  private Object finish(long id, boolean complete, String reason) {
    String result = complete ? "已完成" : "已取消";
    return db.write(result + "/" + id, reason, actor -> {
      var h = participant(db, id, actor, true);
      require(!complete || h.get("sellerId").equals(actor), 403, "只有赠送者可以确认已交付");
      long listing = (long) h.get("listingId");
      if (complete && result.equals(h.get("status"))) {
        h.put("giftStatus", "已完成");
        return h;
      }
      require("待交接".equals(h.get("status")), 409, "交接已结束");
      boolean reopen =
        !complete && db.count("select count(*)" + JOIN + "where g.listing_id=? and " + PUBLIC, listing) == 1;
      String next = complete ? "已完成" : reopen ? "开放申请" : "已关闭";
      String appointment = (String) h.get("appointmentStatus");
      boolean endPlan = "待确认".equals(appointment) || (!complete && "已确认".equals(appointment));
      require(
        db.sql.update(
          "update gift_handover set status=?,cancel_reason=?,finish_time=?,appointment_status=?,appointment_end_reason=? " +
          "where handover_id=? and status='待交接'",
          result,
          reason,
          complete ? LocalDateTime.now(GiftDb.ZONE) : null,
          endPlan ? "已取消" : appointment,
          endPlan ? (complete ? "已交付" : "交接已取消") : null,
          id
        ) ==
        1,
        409,
        "交接状态已变化"
      );
      db.sql.update(
        "update claim_application set status=? where application_id=?",
        result,
        h.get("applicationId")
      );
      db.sql.update("update gift_listing set gift_status=? where listing_id=?", next, listing);
      if (!reopen) endQueue(db, listing);
      notice(h, actor, "交接" + result);
      var response = participant(db, id, actor, false);
      response.put("giftStatus", next);
      return response;
    });
  }
}
