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
class Funds {
  final Db db;
  final PaymentAdapter gateway;

  Funds(Db d, PaymentAdapter p) {
    db = d;
    gateway = p;
  }

  Row op(long t, String type) {
    return db.find(
        "select * from payment_operation where tradeId=? and action=? and result<>'NOT_DEBITED'"
            + " order by requestTime desc limit 1 for update",
        t,
        type);
  }

  String register(Row t, String type, Row ctx) {
    long id = t.n("tradeId");
    if (type.equals("collect")) {
      Row active = op(id, type);
      if (active != null) return active.need("operationId");
      ctx.put(
          "attempt",
          db.one(
                  "select count(*) n from payment_operation where tradeId=? and action='collect'",
                  id)
              .n("n"));
    }
    String key = json(List.of(id, type, ctx.s("source"), ctx.s("requestId"), ctx.s("attempt")));
    ctx.put("businessKey", key);
    ctx.put("applied", false);
    String op = UUID.randomUUID().toString();
    db.j.update(
        "insert into"
            + " payment_operation(operationId,tradeId,action,amount,currency,result,requestTime,mock,context)"
            + " values(?,?,?,?,'CNY','UNKNOWN',?,true,?) on duplicate key update"
            + " operationId=operationId",
        op,
        id,
        type,
        t.price("transactionPrice"),
        db.now(),
        json(ctx));
    return db.one(
            "select operationId from payment_operation where businessKeyHash=sha2(?,256)", key)
        .s("operationId");
  }

  Row collect(long u, long id, String ref) {
    String op =
        db.tx.execute(
            st -> {
              Row t = db.order(id), p = db.payment(id);
              permit(t.n("buyerId") == u);
              check(
                  p != null
                      && p.s("paymentLink").equals("/pages/trade/index?ref=" + ref)
                      && t.is("status", "待付款")
                      && db.now().isBefore(p.time("expireTime")));
              db.one(
                  "select listingId from sale_listing where lockedByTradeId=? and saleStatus='已锁定'",
                  id);
              return register(t, "collect", row("source", p.n("pendingPaymentId")));
            });
    return execute(op);
  }

  Row execute(String key) {
    Row a = db.one("select * from payment_operation where operationId=?", key);
    Row ctx = a.sub("context");
    if (!ctx.is("applied", "true")) {
      Row r = gateway.query(key);
      if (r == null && a.is("action", "collect")) {
        // Fence a registered but unsent instruction against cancellation. A channel
        // tombstone under the original key also blocks delayed dispatch by another worker.
        long tid = a.n("tradeId");
        r =
            db.tx.execute(
                s -> {
                  Row trade = db.order(tid), pending = db.payment(tid);
                  if (trade.is("status", "待付款") && db.now().isBefore(pending.time("expireTime")))
                    return null;
                  return row(
                      "operationId",
                      key,
                      "created",
                      db.now().toString(),
                      "amountFen",
                      a.price("amount").movePointRight(2).longValueExact(),
                      "ref",
                      key);
                });
        if (r != null) r = gateway.excludeUnsent(r);
      }
      if (r == null || r.is("result", "FAILED") && !a.is("action", "collect")) {
        if (a.is("action", "release", "refund")) {
          db.tx.executeWithoutResult(
              st -> {
                Row order = db.order(a.n("tradeId"));
                check(db.payment(order.n("tradeId")).is("paymentStatus", "已支付"));
                db.one(
                    "select listingId from sale_listing where listingId=? and activeTradeId=? and"
                        + " saleStatus='交易中'",
                    order.n("listingId"),
                    order.n("tradeId"));
                boolean release = a.is("action", "release");
                if (release) check(order.get("inspectionPausedAt")==null && !DisputeRequests.pending(db,order.n("tradeId")));
                check(order.is("status", release ? "待确认收货" : "取消处理中"));
                if (!release)
                  check(db.request(order.n("tradeId")).n("requestId") == ctx.n("requestId"));
                check(op(order.n("tradeId"), release ? "refund" : "release") == null);
              });
        }
        Row req =
            row(
                "operationId",
                key,
                "amountFen",
                a.price("amount").movePointRight(2).longValueExact(),
                "source",
                ctx.s("source"),
                "tradeId",
                a.n("tradeId"));
        r =
            switch (a.s("action")) {
              case "collect" -> gateway.collectPayment(req);
              case "release" -> gateway.settleToSeller(req);
              default -> gateway.refundToBuyer(req);
            };
      }
      if (r != null) apply(a, r);
    }
    return db.one(
        "select tradeId,operationId,result,mock from payment_operation where operationId=?", key);
  }

  void apply(Row a, Row r) {
    long id = a.n("tradeId");
    String key = a.s("operationId");
    check(
        key.equals(r.s("operationId"))
            && a.price("amount").movePointRight(2).longValueExact() == r.n("amountFen"));
    db.tx.executeWithoutResult(
        st -> {
          Row t = db.order(id), p = db.payment(id), q = db.request(id);
          Row current =
              db.one("select * from payment_operation where operationId=? for update", key);
          Row ctx = current.sub("context");
          boolean success = r.is("result", "SUCCESS");
          if (ctx.is("applied", "true")) {
            if (success
                && a.is("action", "collect")
                && !current.is("result", "NOT_DEBITED")
                && (!current.is("result", "SUCCESS")
                    || !current.s("providerRef").equals(r.need("ref"))))
              independent(t, key, r.s("ref"));
            if (success && a.is("action", "collect") && current.is("result", "NOT_DEBITED")) {
              Row valid = op(id, "collect");
              if (valid == null
                  || !valid.is("result", "SUCCESS")
                  || !valid.s("providerRef").equals(r.need("ref"))) independent(t, key, r.s("ref"));
            }
            return;
          }
          if (!success && current.is("result", "SUCCESS")) return;
          if (r.is("result", "UNKNOWN") || (!success && !a.is("action", "collect"))) {
            if (a.is("action", "refund"))
              db.update(
                  "update trade_cancellation set executionStatus=? where requestId=?",
                  r.is("result", "UNKNOWN") ? "结果待核对" : "失败",
                  ctx.n("requestId"));
            db.update(
                "update payment_operation set result=? where operationId=?", r.s("result"), key);
            return;
          }
          ctx.put("applied", true);
          db.update(
              "update payment_operation set result=?,context=?,providerRef=?,resultTime=? where"
                  + " operationId=?",
              r.s("result"),
              json(ctx),
              r.need("ref"),
              db.now(),
              key);
          switch (a.s("action")) {
            case "collect" -> {
              if (r.is("result", "NOT_DEBITED")) {
                if (p.is("paymentStatus", "待付款") && !db.now().isBefore(p.time("expireTime")))
                  close(t, "已超时");
                return;
              }
              if (t.is("status", "已关闭", "已取消", "已完成") || p.is("paymentStatus", "已支付")) {
                if (success) independent(t, key, r.s("ref"));
                return;
              }
              LocalDateTime paid = LocalDateTime.parse(r.need("created"));
              if (!success || paid.isAfter(p.time("expireTime"))) {
                close(t, success || r.is("result", "EXPIRED") ? "已超时" : "支付失败");
                if (success) independent(t, key, r.s("ref"));
                return;
              }
              db.update(
                  "update pending_payment set paymentStatus='已支付',paidTime=? where tradeId=? and"
                      + " paymentStatus='待付款'",
                  paid,
                  id);
              db.update(
                  "update sale_listing set saleStatus='交易中',lockedByTradeId=null,activeTradeId=?"
                      + " where lockedByTradeId=?",
                  id,
                  id);
              if (t.is("status", "待付款")) state(id, "待交接");
            }
            case "release" -> {
              check(t.is("status", "待确认收货") && t.get("inspectionPausedAt")==null && !DisputeRequests.pending(db,t.n("tradeId")));
              finish(t, ctx.need("mode"));
            }
            case "refund" -> {
              check(t.is("status", "取消处理中") && q.n("requestId") == ctx.n("requestId"));
              cancel(t, q, false);
            }
            case "independent" -> {} // A separate debit never mutates the order or inventory.
          }
        });
  }

  void independent(Row t, String original, String ref) {
    register(t, "independent", row("source", ref, "original", original));
  }

  void state(long id, String status) {
    db.update(
        "update trade set status=? where tradeId=? and status not in ('已完成','已取消','已关闭')",
        status,
        id);
  }

  void close(Row t, String status) {
    long id = t.n("tradeId");
    db.update(
        "update pending_payment set paymentStatus=? where tradeId=? and paymentStatus='待付款'",
        status,
        id);
    db.j.update(
        "update trade_cancellation set executionStatus='已终止' where tradeId=? and"
            + " executionStatus<>'已终止'",
        id);
    state(id, "已关闭");
    release(id, true);
  }

  void release(long id, boolean locked) {
    String owner = locked ? "lockedByTradeId" : "activeTradeId";
    db.update(
        "update sale_listing set saleStatus='在售'," + owner + "=null where " + owner + "=?", id);
  }

  void cancel(Row t, Row q, boolean locked) {
    long id = t.n("tradeId");
    if (locked)
      db.update(
          "update pending_payment set paymentStatus='已取消' where tradeId=? and paymentStatus='待付款'",
          id);
    db.update(
        "update trade_cancellation set executionStatus='成功' where requestId=? and"
            + " confirmationStatus='已同意'",
        q.n("requestId"));
    db.j.update("update trade_dispute_request set unresolved=0 where tradeId=? and unresolved=1",id);
    state(id, "已取消");
    release(id, locked);
  }

  void finish(Row t, String mode) {
    long id = t.n("tradeId");
    db.update(
        "update trade set status='已完成',receiptConfirmMode=?,receiptConfirmTime=? where tradeId=?"
            + " and receiptConfirmTime is null",
        mode,
        db.now(),
        id);
    db.update(
        "update sale_listing set saleStatus='已售出',activeTradeId=null where activeTradeId=?", id);
    db.j.update(
        "update purchase_intent set status='已关闭' where listingId=? and status in ('待处理','协商中')",
        t.n("listingId"));
  }

  void expire(long id) {
    db.tx.executeWithoutResult(
        st -> {
          Row t = db.order(id), p = db.payment(id);
          db.request(id);
          if (p == null || !p.is("paymentStatus", "待付款") || db.now().isBefore(p.time("expireTime")))
            return;
          if (op(id, "collect") == null) close(t, "已超时");
        });
  }
}
