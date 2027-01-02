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
class Fulfillment {
  @org.springframework.beans.factory.annotation.Autowired Cancellation cancel;
  final Db d;
  final Funds f;
  final Common c;

  Fulfillment(Db d, Funds f, Common c) {
    this.d = d;
    this.f = f;
    this.c = c;
  }

  Row handover(long u, long id, Row b) {
    Row t = d.order(id);
    permit(t.n("sellerId") == u);
    if (t.get("firstHandoverSubmitTime") != null)
      return row("status", t.s("status"), "inspectionDeadline", t.get("inspectionDeadline"));
    check(t.is("status", "待交接"));
    if (!(b.get("handoverImages") instanceof List<?> images) || images.isEmpty())
      throw new Fault(400, "请先上传交接凭证图片");
    c.files(u, images);
    if (b.s("actualHandoverLocation").isBlank()) throw new Fault(400, "请填写交接地点");
    LocalDateTime actual;
    try {
      actual = b.time("actualHandoverTime");
    } catch (DateTimeException | IllegalArgumentException ex) {
      throw new Fault(400, "请选择有效的交接日期和时间");
    }
    boolean online = t.is("paymentMethod", "线上");
    LocalDateTime at = d.now(), deadline = online ? at.plusHours(72) : null;
    d.update(
        "update trade set"
            + " actualHandoverTime=?,actualHandoverLocation=?,handoverNote=?,handoverImages=?,firstHandoverSubmitTime=?,inspectionDeadline=?"
            + " where tradeId=? and firstHandoverSubmitTime is null",
        actual,
        b.need("actualHandoverLocation"),
        b.s("handoverNote"),
        json(b.get("handoverImages")),
        at,
        deadline,
        id);
    if (online) f.state(id, "待确认收货");
    else f.finish(t, "线下自动");
    c.notify(t.n("buyerId"), "交接凭证", id);
    return row("status", online ? "待确认收货" : "已完成", "inspectionDeadline", deadline);
  }

  Row receipt(Long u, long id) {
    String key =
        d.tx.execute(
            st -> {
              Row t = d.order(id);
              if (u != null) permit(t.n("buyerId") == u);
              check(
                  t.is("paymentMethod", "线上")
                      && t.is("status", "待确认收货")
                      && t.get("inspectionPausedAt") == null && t.get("receiptConfirmTime")==null && !DisputeRequests.pending(d,id));
              if (u == null) check(!d.now().isBefore(t.time("inspectionDeadline")));
              check(d.payment(id).is("paymentStatus", "已支付"));
              d.one(
                  "select listingId from sale_listing where listingId=? and saleStatus='交易中' and"
                      + " activeTradeId=?",
                  t.n("listingId"),
                  id);
              Row pay = f.op(id, "collect");
              check(pay != null && pay.is("result", "SUCCESS"));
              check(f.op(id, "refund") == null);
              return f.register(
                  t,
                  "release",
                  row("source", pay.need("providerRef"), "mode", u == null ? "到期自动" : "买家主动"));
            });
    return f.execute(key);
  }

  Row detail(long uid, long id) {
    Row t = d.one("select * from trade where tradeId=?", id);
    d.member(t, uid);
    boolean buyer = t.n("buyerId") == uid, online = t.is("paymentMethod", "线上");
    for (String k :
        List.of("itemSnapshot", "handoverArrangement", "handoverImages", "returnImages"))
      if (t.get(k) != null) t.put(k, ItemService.read(t.s(k)));
    Row p =
        d.find(
            "select paymentStatus,expireTime,paidTime,paymentLink from pending_payment where"
                + " tradeId=?",
            id);
    t.put("peer", c.profile(t.n(buyer ? "sellerId" : "buyerId")).s("nickname"));
    if (p != null) {
      if (!buyer) p.remove("paymentLink");
      t.putAll(p);
    }
    Row pending=d.find("select disputeRequestId,progress,complaintId from trade_dispute_request where tradeId=? and unresolved=1 order by inspectionPausedAt desc limit 1",id);
    if(pending!=null) {
      t.put("disputeRequestId",pending.get("disputeRequestId"));
      t.put("disputeProgress",pending.get("progress"));
    }
    List<String> acts = new ArrayList<>();
    boolean releasing =
        d.find("select operationId from payment_operation where tradeId=? and action='release'", id)
            != null;
    if (t.is("status", "待付款") && buyer && d.now().isBefore(t.time("expireTime"))) acts.add("付款");
    if (t.is("status", "待交接") && !buyer) acts.add("提交交接凭证");
    if (t.is("status", "待确认收货") && buyer && !releasing && pending==null && t.get("inspectionPausedAt")==null) {
      acts.add("确认收货");
      Row activeCase = cancel.cases.current(id,"履约异议");
      if (d.now().isBefore(t.time("inspectionDeadline")) && (activeCase==null || activeCase.is("status","继续履约"))) acts.add("提出异议");
    }
    Row q = d.request(id), caseRow = cancel.cases.current(id, "履约异议");
    if(pending!=null && !pending.s("complaintId").equals(caseRow==null ? "" : caseRow.s("complaintId"))) caseRow=null;
    if (caseRow != null) {
      t.put("complaintId", caseRow.get("complaintId"));
      t.put("caseStatus", caseRow.s("status"));
    }
    if (t.is("status", "待付款", "待交接") && !cancel.delivered(t)
        || t.is("status", "异议处理中") && caseRow != null && caseRow.is("status", "协商取消"))
      acts.add("申请取消");
    if (t.is("status", "异议处理中") && t.get("complaintId")!=null) acts.add("补充证据");
    if (q != null) {
      Row ctx = q.sub("processContext");
      t.put("requestId", q.get("requestId"));
      t.put("executionStatus", q.s("executionStatus"));
      t.put("declaration", q.s("applicantHandoverStatus"));
      if (t.is("status", "取消处理中")) {
        if (q.is("confirmationStatus", "待确认") && q.sub("applicant").n("userId") != uid)
          acts.add("答复取消");
        if (ctx.containsKey("factId") && !ctx.containsKey("delivery")) {
          t.put("complaintId", ctx.get("factId"));
          t.put("caseStatus", cancel.cases.current(id, "交付核查").s("status"));
          acts.add("交付补证");
        }
        if (q.is("confirmationStatus", "已同意")) {
          if (!online && !buyer && ctx.is("delivery", "未交付")) acts.add("确认线下款清");
          if (ctx.containsKey("complaintId")
              && !ctx.containsKey("returnConfirmed")
              && !ctx.containsKey("neverDelivered")) {
            t.put("review", ctx.s("review"));
            if (!ctx.containsKey("returnTime")) {
              if (buyer) acts.add("提交退货凭证");
            } else if (!buyer) acts.add("确认收回");
            else if (ctx.is("review", "暂未证实")) {
              acts.add("补充证据");
              if (!ctx.containsKey("reviewRequested")) acts.add("申请复核");
            }
            else if (!ctx.containsKey("review")) acts.add("退货核实");
          }
        }
      }
    }
    // Do not expose provider references or payment operation context.
    if (online) {
      for (String action : List.of("release", "refund")) {
        Row op = d.find("select result from payment_operation where tradeId=? and action=? order by requestTime desc limit 1", id, action);
        if (op != null) t.put(action + "Result", op.s("result"));
      }
    }
    t.put("serverTime", d.now());
    t.put("actions", acts);
    return t;
  }
}
