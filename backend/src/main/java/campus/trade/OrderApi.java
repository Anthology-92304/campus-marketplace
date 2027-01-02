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

@RestController
@RequestMapping("/api/v1")
class OrderApi {
  @org.springframework.beans.factory.annotation.Autowired TradeReplay replay;
  @org.springframework.beans.factory.annotation.Autowired Db d;
  @org.springframework.beans.factory.annotation.Autowired Common c;
  @org.springframework.beans.factory.annotation.Autowired Funds f;
  @org.springframework.beans.factory.annotation.Autowired TradeService trades;
  @org.springframework.beans.factory.annotation.Autowired Fulfillment h;

  @PostMapping("/trades/{op:links|offline}")
  Row create(@RequestHeader("Idempotency-Key") String key,
      @RequestHeader("Authorization") String a, @PathVariable String op, @RequestBody Row b) {
    long u=c.user(a);
    return Api.ok(replay.run(u,key,op,b.n("conversationId"),b,()->trades.create(u,b,op.equals("links"))));
  }

  // Only the caller's committed response can be recovered. Never re-execute a command here.
  @GetMapping("/request-result")
  Row result(@RequestHeader("Authorization") String auth,
             @RequestHeader("Idempotency-Key") String key) {
    return Api.ok(replay.lookup(c.user(auth),key));
  }

  @GetMapping("/trades")
  Row list(
      @RequestHeader("Authorization") String a,
      @RequestParam(defaultValue = "") String role,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "1") int page) {
    long u = c.user(a);
    check(page > 0);
    String where =
        switch (role) {
          case "buyer" -> "buyerId=?";
          case "seller" -> "sellerId=?";
          default -> "? in (buyerId,sellerId)";
        };
    return Api.ok(
        d.list(
            "select"
                + " tradeId,buyerId,sellerId,status,transactionPrice,paymentMethod,createTime,itemSnapshot->>'$.name'"
                + " name from trade where "
                + where
                + " and (?='' or status=?) order by createTime desc,tradeId limit 20 offset ?",
            u,
            status,
            status,
            (page - 1L) * 20));
  }

  @GetMapping("/trades/{id}")
  Row detail(@RequestHeader("Authorization") String a, @PathVariable long id) {
    return Api.ok(h.detail(c.user(a), id));
  }

  @GetMapping("/payment-links/{ref}")
  Row resolve(@RequestHeader("Authorization") String a, @PathVariable String ref) {
    Row r =
        d.one(
            "select t.tradeId,buyerId,expireTime,paymentAmount from pending_payment p join trade t"
                + " using(tradeId) join sale_listing s on s.lockedByTradeId=t.tradeId where"
                + " paymentLink=? and paymentStatus='待付款' and status='待付款' and expireTime>?",
            "/pages/trade/index?ref=" + ref,
            d.now());
    permit(c.user(a) == r.n("buyerId"));
    r.put("mock", c instanceof Demo);
    return Api.ok(r);
  }

  @PostMapping("/trades/{id}/payments")
  Row pay(@RequestHeader("Idempotency-Key") String key,@RequestHeader("Authorization") String a, @PathVariable long id, @RequestBody Row b) {
    long u=c.user(a);
    return Api.ok(replay.run(u,key,"payments",id,b,()->f.collect(u,id,b.need("ref"))));
  }

  @GetMapping("/trades/{id}/payment")
  Row query(@RequestHeader("Authorization") String a, @PathVariable long id) {
    d.member(d.one("select * from trade where tradeId=?", id), c.user(a));
    return Api.ok(
        d.one(
            "select paymentStatus,expireTime,paidTime,true mock from pending_payment where"
                + " tradeId=?",
            id));
  }

  @PostMapping("/trades/{id}/handover")
  Row deliver(
      @RequestHeader("Authorization") String a,
      @RequestHeader("Idempotency-Key") String key,
      @PathVariable long id,
      @RequestBody Row b) {
    long u = c.user(a);
    return Api.ok(replay.run(u,key,"handover",id, b, () -> h.handover(u, id, b)));
  }

  @PostMapping("/trades/{id}/receipt")
  Row receipt(@RequestHeader("Idempotency-Key") String key,@RequestHeader("Authorization") String a, @PathVariable long id, @RequestBody(required=false) Row b) {
    long u=c.user(a);
    return Api.ok(replay.run(u,key,"receipt",id,b==null?new Row():b,()->h.receipt(u,id)));
  }
}
