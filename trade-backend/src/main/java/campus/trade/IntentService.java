package campus.trade;

import static campus.trade.Db.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@Service
class IntentService {
  final Db db;
  final Common c;

  IntentService(Db d, Common c) {
    db = d;
    this.c = c;
  }

  static final String ACTIVE =
      "select * from purchase_intent where listingId=? and status in ('待处理','协商中') order by"
          + " submitTime,intentId";

  Row eligible(Row s, long buyer, boolean accept) {
    db.one(ItemService.SELECT + ItemService.PUBLIC + " and listingId=?", s.n("listingId"));
    List<Row> live = db.list(ACTIVE + " for update", s.n("listingId"));
    return selectEligible(s, live, buyer, accept);
  }

  // The caller locks the listing and obtains the effective queue in submitTime/intentId order.
  static Row selectEligible(Row s, List<Row> live, long buyer, boolean accept) {
    if (s.is("acceptanceMode", "排队接单") && !live.isEmpty() && live.get(0).n("buyerId") != buyer)
      throw new Fault(409, "请按队列顺位处理");
    Row own = live.stream().filter(r -> r.n("buyerId") == buyer).findFirst().orElse(null);
    if (!accept && own != null) check(own.is("status", "协商中"));
    return own;
  }

  Row submit(long u, Row b) {
    long item = b.n("itemId");
    Row s = db.lock(item),
        i = db.one(ItemService.SELECT + ItemService.PUBLIC + " and i.itemId=?", item);
    permit(i.n("sellerId") != u);
    for (Row r : db.list(ACTIVE, s.n("listingId"))) if (r.n("buyerId") == u) return r;
    long k = id();
    db.update(
        "insert into"
            + " purchase_intent(intentId,listingId,buyerId,sellerId,intendedPrice,handoverTime,handoverLocation,inquiryContent,submitTime,status)"
            + " values(?,?,?,?,?,?,?,?,?,'待处理')",
        k,
        s.n("listingId"),
        u,
        i.n("sellerId"),
        b.s("intendedPrice").isBlank() ? null : b.price("intendedPrice"),
        b.s("handoverTime").isBlank() ? null : b.time("handoverTime"),
        b.get("handoverLocation"),
        b.get("inquiryContent"),
        db.now());
    c.notify(i.n("sellerId"), "购买意向", k);
    return row("intentId", k, "status", "待处理");
  }

  Row handle(long u, long k, String action, Row b) {
    Row s =
        db.lock(
            db.one(
                    "select itemId from sale_listing join purchase_intent using(listingId) where"
                        + " intentId=?",
                    k)
                .n("itemId"));
    if (action.equals("accept")) {
      Row pre = db.one("select buyerId,sellerId from purchase_intent where intentId=?", k);
      permit(pre.n("sellerId") == u);
      open(pre.n("buyerId"), row("itemId", s.n("itemId")));
    }
    Row r = db.one("select * from purchase_intent where intentId=? for update", k);
    permit(u == r.n(action.equals("withdraw") ? "buyerId" : "sellerId"));
    check(r.is("status", "待处理", "协商中"));
    String next =
        switch (action) {
          case "withdraw" -> "已撤回";
          case "reject" -> "已拒绝";
          case "accept" -> {
            check(r.is("status", "待处理"));
            eligible(s, r.n("buyerId"), true);
            yield "协商中";
          }
          default -> throw new IllegalArgumentException();
        };
    db.update(
        "update purchase_intent set status=?,rejectReason=? where intentId=?",
        next,
        next.equals("已拒绝") ? b.get("reason") : null,
        k);
    if (next.equals("协商中"))
      db.update(
          "update purchase_intent set conversationId=(select conversationId from conversation where"
              + " itemId=? and buyerId=? and conversationType='交易') where intentId=?",
          s.n("itemId"),
          r.n("buyerId"),
          k);
    c.notify(r.n(u == r.n("sellerId") ? "buyerId" : "sellerId"), next, k);
    return db.one("select * from purchase_intent where intentId=?", k);
  }

  Row open(long u, Row b) {
    long item = b.n("itemId");
    Row s = db.lock(item);
    long seller =
        db.one(ItemService.SELECT + ItemService.PUBLIC + " and i.itemId=?", item).n("sellerId");
    permit(u != seller);
    Row chat =
        db.find(
            "select * from conversation where itemId=? and buyerId=? and conversationType='交易' for"
                + " update",
            item,
            u);
    long cid = chat == null ? id() : chat.n("conversationId");
    if (chat == null)
      db.update(
          "insert into conversation values(?,?,?,?,'交易',?,?,'正常')",
          cid,
          item,
          u,
          seller,
          db.now(),
          db.now());
    if (b.get("intentId") != null)
      db.update(
          "update purchase_intent set conversationId=? where intentId=? and listingId=? and"
              + " buyerId=? and status in ('待处理','协商中')",
          cid,
          b.n("intentId"),
          s.n("listingId"),
          u);
    return row("conversationId", cid);
  }
}
