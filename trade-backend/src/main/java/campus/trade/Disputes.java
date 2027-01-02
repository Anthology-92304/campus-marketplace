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
class Disputes {
  final Db d;
  final Cases cases;
  final Cancellation cancel;
  final Funds f;
  final Common c;

  Disputes(Db d, Cases cases, Cancellation cancel, Funds f, Common c) {
    this.d = d;
    this.cases = cases;
    this.cancel = cancel;
    this.f = f;
    this.c = c;
  }

  Row process(long u, long id, Row b, boolean admin) {
    Row t = d.order(id);
    if (admin) permit(c.admin(u));
    else d.member(t, u);
    check(t.is("paymentMethod", "线上") && t.is("status", "取消处理中", "待确认收货", "异议处理中"));
    d.payment(id);
    Row q = d.request(id);
    String op = b.need("operation");
    boolean buyer = u == t.n("buyerId"), fact = op.startsWith("交付");
    Row current = cases.current(id, fact ? "交付核查" : "履约异议");
    Row e =
        row(
            "actor",
            u,
            "operation",
            op,
            "note",
            b.s("note"),
            "images",
            b.get("images"),
            "time",
            d.now().toString());
    if (b.get("images") instanceof List<?> imgs && !imgs.isEmpty()) c.files(u, imgs);
    if (!admin && op.equals("提交异议")) {
      permit(buyer);
      b.need("note");
      check(b.get("images") instanceof List<?> refs && !refs.isEmpty());
      check(
          t.is("status", "待确认收货")
              && d.now().isBefore(t.time("inspectionDeadline"))
              && f.op(id, "release") == null);
      check(current == null || current.is("status", "继续履约"));
      return row("complaintId", cases.open(id, null, "履约异议", e));
    }
    check(current != null && current.n("complaintId") == b.n("complaintId"));
    if (admin) b.need("note");
    long cid = current.n("complaintId");
    Long rid = null;
    String state = op;
    if (t.is("status", "取消处理中")) {
      rid = b.n("requestId");
      check(q.n("requestId") == rid);
      Row ctx = q.sub("processContext");
      e.put("requestId", rid);
      if (fact) {
        check(ctx.n("factId") == cid && !ctx.containsKey("delivery"));
        if (admin) {
          check(b.is("operation", "交付已核实", "交付未发生", "交付待补证"));
          if (!op.equals("交付待补证")) ctx.put("delivery", op.equals("交付已核实") ? "已交付" : "未交付");
        } else check(op.equals("交付补证"));
      } else {
        check(
            ctx.n("complaintId") == cid
                && q.is("confirmationStatus", "已同意")
                && !ctx.containsKey("returnConfirmed")
                && !ctx.containsKey("neverDelivered"));
        if (!admin) {
          permit(buyer);
          check(ctx.containsKey("returnTime"));
          if (op.equals("退货核实")) check(!ctx.containsKey("review"));
          else check(b.is("operation", "补充证据", "申请复核") && ctx.is("review", "暂未证实"));
          ctx.put("review", op);
        } else {
          if (op.equals("核实从未交付")) {
            check(t.get("firstHandoverSubmitTime") == null && t.get("handoverImages") == null);
            ctx.put("neverDelivered", true);
          } else {
            check(ctx.containsKey("returnTime") && ctx.is("review", "退货核实", "补充证据", "申请复核"));
            if (ctx.is("review", "申请复核")) permit(u != ctx.n("reviewer"));
            if (op.equals("确认退回")) cancel.confirm(id, ctx, "管理员");
            else if (op.equals("最终未退回")) {
              check(ctx.is("review", "申请复核"));
              cancel.stop(id, q, "异议处理中");
            } else check(op.equals("暂未证实"));
            ctx.put("reviewer", u);
            ctx.put("review", op);
          }
        }
      }
      cancel.context(q, ctx);
    } else {
      check(!fact && f.op(id, "release") == null);
      if (!admin) {
        check(op.equals("补充证据"));
        state = current.s("status");
      } else if (t.is("status", "待确认收货")) {
        check(
            current.is("status", "待核实")
                && d.now().isBefore(t.time("inspectionDeadline"))
                && op.equals("受理"));
        d.update(
            "update trade set inspectionPausedAt=?,status='异议处理中' where tradeId=?", d.now(), id);
      } else {
        check(b.is("operation", "继续履约", "协商取消"));
        if (op.equals("继续履约"))
          d.update(
              "update trade set status='待确认收货',inspectionDeadline=?,inspectionPausedAt=null where"
                  + " tradeId=?",
              d.now()
                  .plus(
                      Duration.between(t.time("inspectionPausedAt"), t.time("inspectionDeadline"))),
              id);
      }
    }
    cases.append(cid, rid, state, e);
    return row("tradeId", id, "complaintId", cid, "result", state);
  }
}
