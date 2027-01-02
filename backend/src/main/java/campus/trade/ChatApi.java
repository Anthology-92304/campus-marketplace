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
class ChatApi {
  @org.springframework.beans.factory.annotation.Autowired TradeReplay replay;
  final Db d;
  final Common c;
  final IntentService i;
  final ConversationService cs;

  ChatApi(Db d, Common c, IntentService i, ConversationService cs) {
    this.d = d;
    this.c = c;
    this.i = i;
    this.cs = cs;
  }

  @GetMapping("/items/{id}/intents")
  Row queue(@RequestHeader("Authorization") String a, @PathVariable long id) {
    Row s =
        d.one(
            "select * from sale_listing join item using(itemId) where itemId=? and sellerId=?",
            id,
            c.user(a));
    var l = d.list(IntentService.ACTIVE, s.n("listingId"));
    for (Row r : l)
      r.put(
          "canAccept", r.is("status", "待处理") && (!s.is("acceptanceMode", "排队接单") || r == l.get(0)));
    return Api.ok(l);
  }

  @GetMapping("/intents")
  Row mine(@RequestHeader("Authorization") String a) {
    var mine = d.list(
            "select p.*,i.name,i.itemId,i.images,t.transactionPrice,t.handoverArrangement from purchase_intent p join sale_listing s using(listingId)"
                + " join item i using(itemId) left join trade t on t.tradeId=(select u.tradeId from trade u"
                + " where u.intentId=p.intentId and u.buyerId=p.buyerId order by u.createTime desc,u.tradeId desc limit 1)"
                + " where p.buyerId=? order by p.submitTime desc",
            c.user(a));
    for (Row r : mine) {
      r.put("images", ItemService.read(r.s("images")));
      if (r.get("handoverArrangement") != null)
        r.put("handoverArrangement", r.sub("handoverArrangement"));
    }
    return Api.ok(mine);
  }

  @GetMapping("/conversations")
  Row chats(@RequestHeader("Authorization") String a) {
    long uid = c.user(a);
    var chats = d.list(
            "select c.*,i.name,i.images,s.listedPrice,(select status from trade where conversationId=c.conversationId"
                + " order by createTime desc limit 1) lastStatus,"
                + " (select m.content from conversation_message m where m.conversationId=c.conversationId"
                + " order by sendTime desc,messageId desc limit 1) latest from conversation c join item i"
                + " using(itemId) join sale_listing s using(itemId) where ? in(c.buyerId,c.sellerId) and conversationType='交易' order"
                + " by lastMessageTime desc",
            uid);
    for (Row chat : chats) {
      boolean buying = uid == chat.n("buyerId");
      chat.put("peer", c.profile(chat.n(buying ? "sellerId" : "buyerId")).s("nickname"));
      chat.put("images", ItemService.read(chat.s("images")));
      Row msg = chat.get("latest") == null ? new Row() : chat.sub("latest");
      chat.put("latest", msg.containsKey("text") ? msg.s("text")
          : msg.containsKey("price") ? "交易方案 · ¥" + msg.s("price")
          : msg.isEmpty() ? "暂无消息" : "确认方案");
    }
    return Api.ok(chats);
  }

  @GetMapping("/conversations/{id}/messages")
  Row messages(
      @RequestHeader("Authorization") String a,
      @PathVariable long id,
      @RequestParam(required = false) Long cursor,
      @RequestParam(required = false) Integer size) {
    d.member(cs.chat(id), c.user(a));
    if (size != null && (size < 1 || size > 100)) throw new IllegalArgumentException();
    String sql = "select * from conversation_message where conversationId=?";
    var args = new ArrayList<Object>();
    args.add(id);
    if (cursor != null) {
      var after =
          d.one(
              "select sendTime from conversation_message where conversationId=? and messageId=?",
              id,
              cursor);
      sql += " and (sendTime,messageId)>(?,?)";
      args.add(after.get("sendTime"));
      args.add(cursor);
    }
    sql += " order by sendTime,messageId";
    if (size != null) {
      sql += " limit ?";
      args.add(size);
    }
    var l = d.list(sql, args.toArray());
    // Only public order summaries, keyed by the exact confirmation, never a payment URL.
    Map<Long, Row> orders = new HashMap<>();
    if (l.stream().anyMatch(m -> m.is("messageType", "confirm"))) {
      for (Row order : d.list(
          "select t.confirmedMessageId,t.tradeId,t.status,t.transactionPrice,t.paymentMethod,"
              + "p.expireTime,p.paymentStatus from trade t left join pending_payment p using(tradeId)"
              + " where t.conversationId=?", id)) {
        order.put("serverTime", d.now());
        orders.put(order.n("confirmedMessageId"), order);
      }
    }
    for (Row r : l) {
      Row order = orders.get(r.n("messageId"));
      if (order != null) r.put("order", order);
      Row msg = r.sub("content");
      msg.remove("linkAttempts");
      r.put("content", msg);
    }
    return Api.ok(l);
  }

  @PostMapping({
    "/intents",
    "/intents/{id}/{op:accept|reject|withdraw}",
    "/conversations",
    "/conversations/{id}/{op:messages|confirm}"
  })
  Row write(
      @RequestHeader("Authorization") String a,
      @RequestHeader("Idempotency-Key") String k,
      @PathVariable(required = false) Long id,
      @PathVariable(required = false) String op,
      @RequestBody Row b,
      jakarta.servlet.http.HttpServletRequest req) {
    long u = c.user(a);
    String path = req.getRequestURI();
    return Api.ok(
        replay.run(
            u, k, op==null ? (path.endsWith("/intents")?"intents":"conversations")
                : op.equals("withdraw")?"withdrawIntent":op,
            id==null ? b.n("itemId") : id,
            b,
            () -> {
              if (path.endsWith("/intents")) return i.submit(u, b);
              if (path.endsWith("/conversations")) return i.open(u, b);
              if (op.equals("confirm")) b.put("type", "confirm");
              if (op.equals("messages")) check(b.is("type", "text", "plan"));
              return path.contains("/intents/") ? i.handle(u, id, op, b) : cs.send(u, id, b);
            }));
  }
}
