package campus.trade;

import static campus.trade.Db.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@Service
class TradeService {
  final Db db;
  final ConversationService cs;
  final PaymentAdapter gateway;
  final ItemService items;

  TradeService(Db d, ConversationService c, PaymentAdapter p, ItemService i) {
    db = d;
    cs = c;
    gateway = p;
    items = i;
  }

  Row prepare(long u, Row b, boolean online, Row link) {
    long item = b.n("itemId"), cid = b.n("conversationId"), mid = b.n("confirmedMessageId");
    Row sale = db.lock(item);
    Row c =
        db.one(
            "select * from conversation where conversationId=? and conversationType='交易' for"
                + " update",
            cid);
    permit(c.n("itemId") == item && u == c.n(online ? "sellerId" : "buyerId"));
    Row m =
        db.one(
            "select * from conversation_message where messageId=? and conversationId=? and"
                + " messageType='confirm' and senderId=? for update",
            mid,
            cid,
            c.n("buyerId"));
    Row old =
        db.find(
            "select tradeId,status,pendingPaymentId,paymentLink,expireTime,paymentMethod from trade"
                + " left join pending_payment using(tradeId) where confirmedMessageId=?",
            mid);
    if (old != null) {
      check(old.is("paymentMethod", online ? "线上" : "线下"));
      return old;
    }
    Row plan = cs.latest(cid, "plan"), body = plan.sub("content"), content = m.sub("content");
    check(
        plan.n("messageId") == m.n("replyToMessageId")
            && body.is("paymentMethod", online ? "线上" : "线下"));
    Row own = cs.intents.eligible(sale, c.n("buyerId"), false);
    Long intent = own == null ? null : own.n("intentId");
    check(Objects.equals(content.get("intentId") == null ? null : content.n("intentId"), intent));
    if (own == null) {
      Row prior =
          db.find(
              "select status,intentId from trade where conversationId=? order by createTime"
                  + " desc,tradeId desc limit 1",
              cid);
      if (prior != null && prior.is("status", "已关闭") && prior.get("intentId") != null)
        intent = prior.n("intentId");
    }
    if (b.get("intentId") != null) check(intent != null && b.n("intentId") == intent);
    Row snap = items.detail(item);
    long tid = id();
    BigDecimal amount = body.price("price");
    if (online) {
      if (link == null) {
        Row active =
            db.find(
                "select content->>'$.linkAttempts.current.operationId' op from conversation_message"
                    + " where messageId=?",
                mid);
        if (active.get("op") != null)
          return parse(
              db.one(
                      "select content->'$.linkAttempts.current' val from conversation_message where"
                          + " messageId=?",
                      mid)
                  .s("val"));
        Row attempt =
            row(
                "operationId",
                "L" + tid,
                "tradeId",
                tid,
                "actor",
                u,
                "amountFen",
                amount.movePointRight(2).longValueExact(),
                "input",
                b,
                "started",
                db.now().toString());
        db.update(
            "update conversation_message set"
                + " content=json_set(content,'$.linkAttempts',json_object('current',cast(? as"
                + " json),'history',coalesce(content->'$.linkAttempts.history',json_array())))"
                + " where messageId=?",
            json(attempt),
            mid);
        return attempt;
      }
      Row cur =
          parse(
              db.one(
                      "select content->'$.linkAttempts.current' val from conversation_message where"
                          + " messageId=?",
                      mid)
                  .s("val"));
      check(
          cur != null
              && cur.s("operationId").equals(link.s("operationId"))
              && !cur.containsKey("void")
              && link.is("result", "SUCCESS"));
      tid = cur.n("tradeId");
    }
    long listing = sale.n("listingId");
    db.update(
        "insert into"
            + " trade(tradeId,listingId,buyerId,sellerId,intentId,conversationId,confirmedMessageId,itemSnapshot,transactionPrice,paymentMethod,handoverArrangement,createTime,status)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
        tid,
        listing,
        c.n("buyerId"),
        c.n("sellerId"),
        intent,
        cid,
        mid,
        json(snap),
        amount,
        body.s("paymentMethod"),
        json(body),
        db.now(),
        online ? "待付款" : "待交接");
    Row result = row("tradeId", tid, "status", online ? "待付款" : "待交接");
    if (online) {
      LocalDateTime created = LocalDateTime.parse(link.need("created")),
          end = created.plusHours(24);
      check(db.now().isBefore(end));
      String path = "/pages/trade/index?ref=" + link.need("ref");
      long pid = id();
      db.update(
          "insert into pending_payment values(?,?,?,?,?,?,'待付款',null)",
          pid,
          tid,
          path,
          amount,
          created,
          end);
      db.update(
          "update sale_listing set saleStatus='已锁定',lockedByTradeId=? where listingId=? and"
              + " saleStatus='在售'",
          tid,
          listing);
      finishAttempt(mid, link, "生效");
      result.putAll(row("paymentLink", path, "pendingPaymentId", pid, "expireTime", end));
    } else
      db.update(
          "update sale_listing set saleStatus='交易中',activeTradeId=? where listingId=? and"
              + " saleStatus='在售'",
          tid,
          listing);
    if (own != null)
      db.update(
          "update purchase_intent set status='已转交易',conversationId=? where intentId=? and"
              + " status='协商中'",
          cid,
          intent);
    cs.intents.c.notify(c.n("buyerId"), "交易创建", tid);
    return result;
  }

  void finishAttempt(long mid, Row link, String state) {
    db.update(
        "update conversation_message set"
            + " content=json_remove(json_array_append(content,'$.linkAttempts.history',json_object('attempt',content->'$.linkAttempts.current','ref',?,'result',?)),'$.linkAttempts.current')"
            + " where messageId=? and content->>'$.linkAttempts.current.operationId'=?",
        link.s("ref"),
        state,
        mid,
        link.s("operationId"));
  }

  Row create(long u, Row b, boolean online) {
    Row a = db.tx.execute(st -> prepare(u, b, online, null));
    if (!online || !a.containsKey("operationId")) return a;
    return resume(a);
  }

  Row resume(Row a) {
    Row b = parse(json(a.get("input")));
    long mid = b.n("confirmedMessageId");
    Row link = gateway.query(a.need("operationId"));
    if (link == null) link = gateway.generateLink(a);
    final Row verified = link;
    if (link.is("result", "FAILED")) {
      db.tx.executeWithoutResult(st -> finishAttempt(mid, verified, "失败"));
      throw new Fault(409, "发链失败");
    }
    if (link.is("result", "UNKNOWN")) throw new Fault(503, "正在核查原链接");
    try {
      return db.tx.execute(st -> prepare(a.n("actor"), b, true, verified));
    } catch (RuntimeException ex) {
      // Serialize compensation with final creation on the confirmation row.
      boolean clean =
          db.tx.execute(
              st -> {
                db.one(
                    "select messageId from conversation_message where messageId=? for update", mid);
                if (db.find("select tradeId from trade where confirmedMessageId=?", mid) != null)
                  return false;
                return db.j.update(
                            "update conversation_message set"
                                + " content=json_set(content,'$.linkAttempts.current.void',1) where"
                                + " messageId=? and"
                                + " content->>'$.linkAttempts.current.operationId'=?",
                            mid,
                            a.s("operationId"))
                        > 0
                    || db.find(
                            "select messageId from conversation_message where messageId=? and"
                                + " content->>'$.linkAttempts.current.operationId'=? and"
                                + " content->'$.linkAttempts.current.void' is not null",
                            mid,
                            a.need("operationId"))
                        != null;
              });
      if (clean && gateway.invalidateLink(link).is("result", "VOID"))
        db.tx.executeWithoutResult(st -> finishAttempt(mid, verified, "作废"));
      throw ex;
    }
  }
}
