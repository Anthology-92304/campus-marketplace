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
class ConversationService {
  final Db db;
  final IntentService intents;

  ConversationService(Db d, IntentService i) {
    db = d;
    intents = i;
  }

  Row chat(long id) {
    return db.one(
        "select * from conversation where conversationId=? and conversationType='交易'", id);
  }

  Row latest(long id, String type) {
    return db.find(
        "select * from conversation_message where conversationId=? and messageType=? order by"
            + " sendTime desc,messageId desc limit 1",
        id,
        type);
  }

  Row send(long uid, long id, Row b) {
    Row s = db.lock(chat(id).n("itemId"));
    Row r = db.one("select * from conversation where conversationId=? and conversationType='交易' for update", id);
    db.member(r, uid);
    String type = b.need("type");
    Row content;
    Long reply = null;
    if (type.equals("plan")) {
      permit(uid == r.n("sellerId"));
      db.one(ItemService.SELECT + ItemService.PUBLIC + " and i.itemId=?", r.n("itemId"));
      Row previous =
          db.find(
              "select t.status,t.tradeId,coalesce(p.resultTime,pp.expireTime) ended from trade t"
                  + " join pending_payment pp using(tradeId) left join (select"
                  + " tradeId,max(resultTime) resultTime from payment_operation where"
                  + " action='collect' group by tradeId) p using(tradeId) where conversationId=?"
                  + " order by t.createTime desc,t.tradeId desc limit 1",
              id);
      if (previous != null && previous.is("status", "已关闭")) {
        Row last =
            db.one(
                "select messageId,sendTime from conversation_message where conversationId=? and"
                    + " messageType='confirm' order by sendTime desc limit 1",
                id);
        if (db.find(
                "select messageId from conversation_message where conversationId=? and senderId=?"
                    + " and messageType='text' and sendTime>? and"
                    + " json_extract(content,'$.renew')=true and content->>'$.closedTradeId'=? and"
                    + " sendTime>=?",
                id,
                r.n("buyerId"),
                last.time("sendTime"),
                previous.n("tradeId"),
                previous.time("ended"))
            == null) throw new Fault(409, "请先由买家重新表达购买意愿");
      }
      check(b.is("paymentMethod", "线上", "线下"));
      content =
          row(
              "price",
              b.price("price"),
              "time",
              b.need("time"),
              "location",
              b.need("location"),
              "paymentMethod",
              b.s("paymentMethod"));
    } else if (type.equals("confirm")) {
      permit(uid == r.n("buyerId"));
      db.one(ItemService.SELECT + ItemService.PUBLIC + " and i.itemId=?", r.n("itemId"));
      reply = b.n("messageId");
      Row plan = latest(id, "plan");
      check(plan != null && plan.n("messageId") == reply);
      Row prior = latest(id, "confirm");
      if (prior != null && prior.n("replyToMessageId") == reply)
        return row("confirmedMessageId", prior.n("messageId"));
      Row own = intents.eligible(s, uid, false);
      content = row("plan", reply, "intentId", own == null ? null : own.n("intentId"));
    } else {
      check(type.equals("text"));
      boolean renew = b.is("renew", "true");
      Long closed = null;
      if (renew) {
        permit(uid == r.n("buyerId"));
        closed =
            db.one(
                    "select tradeId from trade where conversationId=? order by createTime"
                        + " desc,tradeId desc limit 1",
                    id)
                .n("tradeId");
        check(
            db.one(
                    "select status from trade where conversationId=? order by createTime"
                        + " desc,tradeId desc limit 1",
                    id)
                .is("status", "已关闭"));
      }
      content = row("text", b.need("text"), "renew", renew, "closedTradeId", closed);
    }
    long key = id();
    LocalDateTime now = db.now();
    if (r.get("lastMessageTime") != null && !now.isAfter(r.time("lastMessageTime")))
      now = r.time("lastMessageTime").plusNanos(1000);
    db.update(
        "insert into conversation_message values(?,?,?,?,?,?,?,null)",
        key,
        id,
        uid,
        type,
        json(content),
        reply,
        now);
    db.update("update conversation set lastMessageTime=? where conversationId=?", now, id);
    return row(type.equals("confirm") ? "confirmedMessageId" : "messageId", key);
  }
}
