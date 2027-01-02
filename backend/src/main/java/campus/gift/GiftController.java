package campus.gift;

import static campus.gift.Api.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class GiftController {

  final GiftDb db;

  GiftController(GiftDb db) {
    this.db = db;
  }

  static final String JOIN = " from gift_listing g join item i on g.item_id=i.item_id ";
  static final String CARD =
    "select g.*,i.name,i.description,i.category,i.images,i.seller_id,i.content_version," +
    "i.visibility_status,i.publish_time,u.nickname" +
    JOIN +
    "join gift_account u on u.id=i.seller_id ";
  static final String PUBLIC =
    " i.visibility_status='已公开' and i.deleted_at is null and exists " +
    "(select 1 from gift_audit a where a.item_id=i.item_id and a.content_version=i.content_version and a.decision='通过') ";
  static final String OPEN = PUBLIC + " and g.gift_status='开放申请' ";
  static final String ORDER = " order by i.publish_time desc,i.item_id desc";

  record Form(
    @NotBlank @Size(max = 80) String name,
    @NotBlank @Size(max = 32) String category,
    @NotBlank @Size(max = 24) String conditionLevel,
    @NotBlank @Size(max = 1000) String description,
    @NotNull @Size(min = 1, max = 6) List<@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String> images,
    Integer contentVersion
  ) {}

  @GetMapping("/gifts")
  Object search(
    @RequestParam(defaultValue = "") String keyword,
    @RequestParam(defaultValue = "") String category,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    return db.page(
      CARD +
      " where " +
      OPEN +
      " and (?='' or i.category=?) and " +
      "locate(lower(?),lower(concat(i.name,' ',i.description)))>0" +
      ORDER,
      page,
      size,
      category,
      category,
      keyword.strip()
    );
  }

  @GetMapping("/gifts/{id}")
  Object detail(@PathVariable long id) {
    var gift = db.one(CARD + " where g.listing_id=? and " + PUBLIC, id);
    boolean allowed = "开放申请".equals(gift.get("giftStatus"));
    if (db.request.getHeader("Authorization") != null) {
      long actor = db.user();
      allowed =
        allowed &&
        !gift.get("sellerId").equals(actor) &&
        db.count("select count(*) from claim_application where listing_id=? and applicant_id=?", id, actor) ==
        0 &&
        db.count("select count(*) from gift_account where id=? and eligible=true", actor) == 1;
    } else allowed = false;
    gift.put("canApply", allowed);
    return ok(gift);
  }

  @GetMapping("/gifts/mine")
  Object mine(
    @RequestParam(defaultValue = "") String giftStatus,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    return db.page(
      CARD.replace(
        "select g.*",
        "select a.reason as review_reason," +
        "(select count(*) from claim_application c where c.listing_id=g.listing_id) as claim_count,g.*"
      ) +
      "left join gift_audit a on a.item_id=i.item_id and a.content_version=i.content_version " +
      "where i.seller_id=? and (?='' or g.gift_status=?) order by g.listing_id desc",
      page,
      size,
      db.user(),
      giftStatus,
      giftStatus
    );
  }

  @PostMapping("/gifts")
  Object publish(@Valid @RequestBody Form form) {
    return save(null, form);
  }

  @PutMapping("/gifts/{id}")
  Object edit(@PathVariable long id, @Valid @RequestBody Form form) {
    return save(id, form);
  }

  private Object save(Long listing, Form f) {
    return db.write("save/" + listing, f, actor -> {
      for (String ref : f.images()) FilesController.check(db, actor, ref, "gift");
      String images = String.join(",", f.images());
      long item, id;
      int version = 1;
      if (listing == null) {
        item = db.insert(
          "insert into item(seller_id,name,category,description,images) values(?,?,?,?,?)",
          actor,
          f.name().strip(),
          f.category(),
          f.description().strip(),
          images
        );
        id = db.insert(
          "insert into gift_listing(item_id,condition_level) values(?,?)",
          item,
          f.conditionLevel()
        );
      } else {
        id = listing;
        var gift = lock(db, id);
        require(gift.get("sellerId").equals(actor), 403, "仅发布者可修改");
        require(Objects.equals(gift.get("contentVersion"), f.contentVersion()), 409, "版本已更新");
        require(
          ("已退回".equals(gift.get("visibilityStatus")) || "开放申请".equals(gift.get("giftStatus"))) &&
          db.count("select count(*) from claim_application where listing_id=?", id) == 0,
          409,
          "当前状态不能修改"
        );
        item = (long) gift.get("itemId");
        version = f.contentVersion() + 1;
        db.sql.update(
          "update item set name=?,category=?,description=?,images=?,content_version=?,visibility_status='待审核',publish_time=null where item_id=?",
          f.name().strip(),
          f.category(),
          f.description().strip(),
          images,
          version,
          item
        );
        db.sql.update(
          "update gift_listing set condition_level=?,gift_status='未开放' where listing_id=?",
          f.conditionLevel(),
          id
        );
      }
      db.request.setAttribute(GiftRequestLog.OPERATION, "save/" + id);
      // Keep the exact submitted version even when a later edit replaces the item.
      db.sql.update(
        "insert into gift_review_task(item_id,content_version,content_snapshot) values(?,?,?)",
        item, version, db.json.valueToTree(new Form(
            f.name().strip(), f.category(), f.conditionLevel(), f.description().strip(), f.images(), version
          )).toString()
      );
      return Map.of(
        "itemId",
        item,
        "listingId",
        id,
        "contentVersion",
        version,
        "visibilityStatus",
        "待审核",
        "giftStatus",
        "未开放"
      );
    });
  }

  static Map<String, Object> lock(GiftDb db, long listing) {
    return db.one(
      "select g.*,i.seller_id,i.content_version,i.visibility_status,i.name" +
      JOIN +
      "where g.listing_id=? and i.deleted_at is null for update",
      listing
    );
  }

  void moderator(long id) {
    require(
      db.count("select count(*) from gift_account where id=? and moderator=true", id) == 1,
      403,
      "需要审核权限"
    );
  }

  @GetMapping("/gift-reviews")
  Object reviews(
    @RequestParam(defaultValue = "待审核") String visibilityStatus,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "12") int size
  ) {
    long actor = db.user();
    moderator(actor);
    require(Set.of("待审核", "已公开").contains(visibilityStatus), 400, "展示状态无效");
    return db.page(
      CARD + "where i.visibility_status=? and i.deleted_at is null and i.seller_id<>? order by g.listing_id desc",
      page, size, visibilityStatus, actor
    );
  }

  record Review(
    @Positive int contentVersion,
    @NotNull @Pattern(regexp = "通过|驳回|停止展示") String decision,
    @Size(max = 500) String reason
  ) {}

  private Map<String, Object> reviewTarget(long id, long actor, int version) {
    moderator(actor);
    var gift = lock(db, id);
    require(!gift.get("sellerId").equals(actor), 403, "不能审核自己的赠品");
    require(gift.get("contentVersion").equals(version), 409, "送审版本已更新");
    return gift;
  }

  @PostMapping("/gift-reviews/{id}")
  Object review(@PathVariable long id, @Valid @RequestBody Review review) {
    return db.write("review/" + id, review, actor -> reviewTarget(id, actor, review.contentVersion()), actor -> {
      var g = reviewTarget(id, actor, review.contentVersion());
      long seller = (long) g.get("sellerId");
      boolean restrict = review.decision().equals("停止展示"), pass = review.decision().equals("通过");
      String reason = review.reason() == null ? null : review.reason().strip();
      require(pass || (reason != null && !reason.isBlank()), 400, "请说明原因");
      String visibility = restrict ? "停止展示" : pass ? "已公开" : "已退回";
      if (restrict) {
        require("已公开".equals(g.get("visibilityStatus")), 409, "展示状态已变化");
        db.sql.update(
          "insert into gift_restriction(item_id,content_version,operator_id,reason) values(?,?,?,?)",
          g.get("itemId"), review.contentVersion(), actor, reason
        );
      } else {
        var previous = db.rows(
          "select reviewer,decision,reason from gift_audit where item_id=? and content_version=?",
          g.get("itemId"), review.contentVersion()
        );
        if (!previous.isEmpty()) {
          var original = previous.get(0);
          require(
            original.get("reviewer").equals(actor) && original.get("decision").equals(review.decision())
              && Objects.equals(original.get("reason"), reason),
            409, "该版本已有不同审核结果"
          );
          return Map.of("visibilityStatus", visibility);
        }
        require("待审核".equals(g.get("visibilityStatus")), 409, "审核状态已变化");
        db.sql.update(
          "insert into gift_audit(item_id,content_version,reviewer,decision,reason) values(?,?,?,?,?)",
          g.get("itemId"), review.contentVersion(), actor, review.decision(), reason
        );
        db.sql.update(
          "update gift_review_task set reviewed_at=current_timestamp(3) where item_id=? and content_version=?",
          g.get("itemId"), review.contentVersion()
        );
      }
      db.sql.update(
        "update item set visibility_status=?,publish_time=case when ?='已公开' then current_timestamp(3) else publish_time end where item_id=?",
        visibility,
        visibility,
        g.get("itemId")
      );
      if (pass) db.sql.update("update gift_listing set gift_status='开放申请' where listing_id=?", id);
      if (restrict && "开放申请".equals(g.get("giftStatus"))) {
        db.sql.update("update gift_listing set gift_status='已关闭' where listing_id=?", id);
        endQueue(db, id);
      }
      db.notify(seller, id, "《" + g.get("name") + "》" + visibility);
      return Map.of("visibilityStatus", visibility);
    });
  }

  static void endQueue(GiftDb db, long id) {
    db.sql.update(
      "insert into gift_notice(recipient,listing_id,body) select applicant_id,listing_id,'赠送已结束，您的申请未获选' " +
      "from claim_application where listing_id=? and status='待处理'",
      id
    );
    db.sql.update("update claim_application set status='未获选' where listing_id=? and status='待处理'", id);
  }
}
