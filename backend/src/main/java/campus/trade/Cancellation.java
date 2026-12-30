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
class Cancellation {
  final Db d;
  final Funds f;
  final Cases cases;
  final Common c;

  Cancellation(Db d, Funds f, Cases cases, Common c) {
    this.d = d;
    this.f = f;
    this.cases = cases;
    this.c = c;
  }

  boolean delivered(Row t) {
    return t.get("firstHandoverSubmitTime") != null
        || d.find(
                "select requestId from trade_cancellation where tradeId=? and"
                    + " processContext->>'$.delivery'='已交付'",
                t.n("tradeId"))
            != null;
  }

  Row submit(long u, long id, Row b) {
    Row t = d.order(id);
    d.member(t, u);
    d.payment(id);
    Row last = d.request(id);
    check(b.is("handoverStatus", "已交付", "未交付"));
    Row dispute = cases.current(id, "履约异议");
    boolean negotiated = t.is("status", "异议处理中") && dispute != null && dispute.is("status", "协商取消");
    check(negotiated || t.is("status", "待付款", "待交接") && !delivered(t));
    check(!t.is("paymentMethod", "线下") || b.is("handoverStatus", "未交付"));
    long rid = id();
    LocalDateTime now = d.now();
    if (last != null && !now.isAfter(last.time("submitTime")))
      now = last.time("submitTime").plusNanos(1000);
    Row ctx =
        negotiated ? row("complaintId", dispute.n("complaintId"), "delivery", "已交付") : new Row();
    d.update(
        "insert into"
            + " trade_cancellation(requestId,tradeId,applicant,reason,submitTime,confirmationStatus,executionStatus,applicantHandoverStatus,processContext)"
            + " values(?,?,?,?,?,'待确认','未开始',?,?)",
        rid,
        id,
        json(row("userId", u)),
        b.need("reason"),
        now,
        b.s("handoverStatus"),
        json(ctx));
    d.update(
        "update trade set"
            + " status='取消处理中',cancellationApplicant=?,cancellationReason=?,cancellationStatus='待确认',returnTime=null,returnImages=null,returnConfirmTime=null"
            + " where tradeId=?",
        u == t.n("buyerId") ? "买家" : "卖家",
        b.s("reason"),
        id);
    return row("requestId", rid, "tradeId", id, "status", "取消处理中");
  }

  Row reply(long u, long request, Row b) {
    long id =
        d.one("select tradeId from trade_cancellation where requestId=?", request).n("tradeId");
    Row t = d.one("select * from trade where tradeId=? for update", id);
    d.member(t, u);
    Row q = d.request(id);
    check(q.n("requestId") == request);
    permit(q.sub("applicant").n("userId") != u);
    check(b.is("decision", "同意", "拒绝") && b.is("handoverStatus", "已交付", "未交付"));
    String decision = "已" + b.s("decision");
    if (!q.is("confirmationStatus", "待确认")) {
      check(
          q.is("confirmationStatus", decision)
              && q.is("responderHandoverStatus", b.s("handoverStatus")));
      return row("tradeId", id, "requestId", request);
    }
    check(t.is("status", "取消处理中"));
    d.update(
        "update trade_cancellation set"
            + " responder=?,responseTime=?,confirmationStatus=?,executionStatus=?,responderHandoverStatus=?"
            + " where requestId=?",
        json(row("userId", u)),
        d.now(),
        decision,
        decision.equals("已同意") ? "处理中" : "已终止",
        b.need("handoverStatus"),
        request);
    d.update("update trade set cancellationStatus=? where tradeId=?", decision, id);
    return row("tradeId", id, "requestId", request);
  }

  void context(Row q, Row ctx) {
    d.update(
        "update trade_cancellation set processContext=? where requestId=?",
        json(ctx),
        q.n("requestId"));
  }

  void stop(long id, Row q, String state) {
    d.update(
        "update trade_cancellation set executionStatus='已终止' where requestId=?", q.n("requestId"));
    f.state(id, state);
  }

  // Called only after reply/payment commits. Re-read ownership under the global lock order.
  void advance(long id) {
    String key =
        d.tx.execute(
            st -> {
              Row t = d.order(id);
              if (!t.is("status", "取消处理中")) return null;
              Row p = d.payment(id), q = d.request(id);
              if (q.is("confirmationStatus", "待确认")) return null;
              Row ctx = q.sub("processContext");
              boolean negotiated = ctx.containsKey("complaintId");
              if (!negotiated && !ctx.containsKey("delivery")) {
                if (p != null
                    && !q.s("applicantHandoverStatus").equals(q.s("responderHandoverStatus"))) {
                  if (!ctx.containsKey("factId")) {
                    ctx.put("factId", cases.open(id, q.n("requestId"), "交付核查", new Row()));
                    context(q, ctx);
                  }
                  return null;
                }
                ctx.put(
                    "delivery",
                    q.is("applicantHandoverStatus", "已交付") || q.is("responderHandoverStatus", "已交付")
                        ? "已交付"
                        : "未交付");
                context(q, ctx);
              }
              Row pay = f.op(id, "collect");
              if (p != null && p.is("paymentStatus", "待付款")) {
                if (pay != null) return null;
                if (!d.now().isBefore(p.time("expireTime"))) {
                  f.close(t, "已超时");
                  return null;
                }
                if (ctx.is("delivery", "已交付")) return null;
              }
              if (!negotiated && ctx.is("delivery", "已交付")) {
                stop(id, q, "待交接");
                return null;
              }
              if (q.is("confirmationStatus", "已拒绝")) {
                stop(
                    id,
                    q,
                    negotiated
                        ? "异议处理中"
                        : p != null && p.is("paymentStatus", "待付款") ? "待付款" : "待交接");
                return null;
              }
              if (p == null) {
                if (ctx.is("cleared", "true")) f.cancel(t, q, false);
                return null;
              }
              if (p.is("paymentStatus", "待付款")) {
                f.cancel(t, q, true);
                return null;
              }
              if (negotiated
                  && !ctx.is("returnConfirmed", "true")
                  && !ctx.is("neverDelivered", "true")) return null;
              check(pay != null && p.is("paymentStatus", "已支付") && f.op(id, "release") == null);
              d.one("select listingId from sale_listing where activeTradeId=?", id);
              Row refund = f.op(id, "refund");
              if (refund != null) return null;
              return f.register(
                  t,
                  "refund",
                  row("source", pay.need("providerRef"), "requestId", q.n("requestId")));
            });
    if (key != null) f.execute(key);
  }

  Row proof(long u, long id, String op, Row b) {
    Row t = d.order(id);
    d.member(t, u);
    check(t.is("status", "取消处理中"));
    d.payment(id);
    Row q = d.request(id);
    check(q.n("requestId") == b.n("requestId") && q.is("confirmationStatus", "已同意"));
    Row ctx = q.sub("processContext");
    if (op.equals("cleared")) {
      permit(t.n("sellerId") == u);
      check(t.is("paymentMethod", "线下") && ctx.is("delivery", "未交付"));
      ctx.put("cleared", true);
    } else {
      check(
          ctx.containsKey("complaintId")
              && !ctx.containsKey("returnConfirmed")
              && !ctx.containsKey("neverDelivered"));
      if (op.equals("return-proof")) {
        permit(t.n("buyerId") == u);
        c.files(u, b.get("returnImages"));
        check(!ctx.containsKey("returnTime"));
        ctx.put("returnTime", b.need("returnTime"));
        ctx.put("returnImages", b.get("returnImages"));
        d.update(
            "update trade set returnTime=?,returnImages=? where tradeId=?",
            b.time("returnTime"),
            json(b.get("returnImages")),
            id);
      } else {
        permit(t.n("sellerId") == u);
        check(ctx.containsKey("returnTime"));
        confirm(id, ctx, "卖家");
      }
    }
    context(q, ctx);
    return row("tradeId", id, "requestId", q.n("requestId"));
  }

  void confirm(long id, Row ctx, String by) {
    LocalDateTime now = d.now();
    ctx.put("returnConfirmed", true);
    ctx.put("confirmedBy", by);
    ctx.put("returnConfirmTime", now.toString());
    d.update("update trade set returnConfirmTime=? where tradeId=?", now, id);
  }
}
