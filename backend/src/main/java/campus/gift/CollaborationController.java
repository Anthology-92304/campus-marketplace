package campus.gift;

import static campus.gift.Api.*;
import static campus.gift.HandoverController.participant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class CollaborationController {

  final GiftDb db;

  CollaborationController(GiftDb db) {
    this.db = db;
  }

  @GetMapping("/gift-profile")
  Object profile() {
    return ok(db.one("select id,nickname,eligible,moderator from gift_account where id=?", db.user()));
  }

  @GetMapping("/gift-notices")
  Object notices(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "12") int size) {
    return db.page(
      "select n.*,i.name from gift_notice n join gift_listing g on g.listing_id=n.listing_id " +
      "join item i on i.item_id=g.item_id where n.recipient=? order by n.id desc",
      page,
      size,
      db.user()
    );
  }

  record Open(
    @Positive long itemId,
    @Positive long handoverId,
    @NotNull @Pattern(regexp = "赠送") String conversationType
  ) {}

  record Message(@NotBlank @Size(max = 500) String body) {}

  record Complaint(
    @Positive long targetId,
    @NotNull @Pattern(regexp = "赠送交接") String targetType,
    @NotBlank @Size(max = 80) String reason,
    @NotBlank @Size(max = 1000) String description,
    @Size(max = 6) List<@NotBlank String> evidence
  ) {}

  @PostMapping("/conversations")
  Object open(@Valid @RequestBody Open command) {
    return db.write("open/" + command.handoverId(), command, actor -> {
      var h = participant(db, command.handoverId(), actor, true);
      require(h.get("itemId").equals(command.itemId()), 400, "物品与交接不一致");
      if (h.get("conversationId") != null) return Map.of("conversationId", h.get("conversationId"));
      require("待交接".equals(h.get("status")), 409, "交接已结束");
      long conversation = db.insert(
        "insert into gift_conversation(handover_id) values(?)",
        command.handoverId()
      );
      db.sql.update(
        "update gift_handover set conversation_id=? where handover_id=?",
        conversation,
        command.handoverId()
      );
      return Map.of("conversationId", conversation);
    });
  }

  private Map<String, Object> chat(long id, long actor, boolean write) {
    long handover = (long) db.one("select handover_id from gift_conversation where id=?", id).get("handoverId");
    return participant(db, handover, actor, write);
  }

  @GetMapping("/conversations/{id}/messages")
  Object history(
    @PathVariable long id,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "30") int size
  ) {
    chat(id, db.user(), false);
    return db.page("select * from gift_message where conversation_id=? order by id desc", page, size, id);
  }

  @PostMapping("/conversations/{id}/messages")
  Object message(@PathVariable long id, @Valid @RequestBody Message m) {
    return db.write("message/" + id, m, actor -> {
      var h = chat(id, actor, true);
      require("待交接".equals(h.get("status")), 409, "交接结束后仅可查看历史消息");
      long message = db.insert(
        "insert into gift_message(conversation_id,sender_id,body) values(?,?,?)",
        id,
        actor,
        m.body().strip()
      );
      db.notify(
        (long) h.get(h.get("sellerId").equals(actor) ? "applicantId" : "sellerId"),
        (long) h.get("listingId"),
        "收到新的交接消息"
      );
      return Map.of("messageId", message);
    });
  }

  @PostMapping("/complaints")
  Object report(@Valid @RequestBody Complaint c) {
    return db.write("complaint/" + c.targetId(), c, actor -> {
      var h = participant(db, c.targetId(), actor, true);
      List<String> refs = c.evidence() == null ? List.of() : c.evidence();
      for (String ref : refs) {
        FilesController.check(db, actor, ref, "evidence");
        require(db.count("select count(*) from gift_evidence where ref=? and handover_id=?",
          ref, c.targetId()) == 1, 403, "凭证不属于本次交接");
      }
      long id = db.insert(
        "insert into gift_complaint(handover_id,submitter_id,reason,description,evidence) values(?,?,?,?,?)",
        c.targetId(),
        actor,
        c.reason(),
        c.description(),
        String.join(",", refs)
      );
      db.notify(actor, (long) h.get("listingId"), "交接投诉已提交，案件编号 " + id);
      return Map.of("complaintId", id, "status", "已提交");
    });
  }
}
