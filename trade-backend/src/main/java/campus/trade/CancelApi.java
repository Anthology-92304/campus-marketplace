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
class CancelApi {
  @org.springframework.beans.factory.annotation.Autowired TradeReplay replay;
  final Db d;
  final Common c;
  final Cancellation x;
  final Disputes cases;

  CancelApi(Db db, Common c, Cancellation x, Disputes cases) {
    d = db;
    this.c = c;
    this.x = x;
    this.cases = cases;
  }

  @GetMapping("/trades/{id}/cancellations")
  Row history(@RequestHeader("Authorization") String a, @PathVariable long id) {
    d.member(d.one("select * from trade where tradeId=?", id), c.user(a));
    return Api.ok(
        d.list(
            "select"
                + " requestId,reason,submitTime,responseTime,confirmationStatus,executionStatus,applicantHandoverStatus,responderHandoverStatus"
                + " from trade_cancellation where tradeId=? order by submitTime desc",
            id));
  }

  @PostMapping({
    "/trades/{id}/{op:cancellations|return-proof|return-confirmation|cleared|disputes}",
    "/cancellations/{id}/{op:reply}",
    "/admin/trades/{id}/{op:decision}"
  })
  ResponseEntity<Row> write(
      @RequestHeader("Authorization") String a,
      @RequestHeader("Idempotency-Key") String key,
      @PathVariable long id,
      @PathVariable String op,
      @RequestBody Row b) {
    long u = c.user(a);
    Row res =
        replay.run(
            u,key,op,id,
            b,
            () ->
                switch (op) {
                  case "cancellations" -> x.submit(u, id, b);
                  case "reply" -> x.reply(u, id, b);
                  case "disputes", "decision" -> cases.process(u, id, b, op.equals("decision"));
                  default -> x.proof(u, id, op, b);
                });
    // Capture the first post-commit outcome. A retry must not advance a later cancellation.
    if (!res.containsKey("disputeRequestId")) {
      res = replay.finish(u,key,op,id,b,res,initial -> {
        long tid=initial.n("tradeId");
        x.advance(tid);
        if (op.equals("reply")) {
          Row ctx=d.one("select processContext from trade_cancellation where requestId=?",id).sub("processContext");
          if (ctx.containsKey("factId") && !ctx.containsKey("delivery")) {
            initial.put("complaintId",ctx.get("factId"));
            return initial;
          }
        }
        initial.put("status",d.one("select status from trade where tradeId=?",tid).s("status"));
        return initial;
      });
      if (op.equals("reply") && res.containsKey("complaintId"))
        return ResponseEntity.status(409)
            .body(row("code","HANDOVER_CONFLICT","msg","答复已保存，待平台核查交付事实","data",res));
    }
    return ResponseEntity.ok(Api.ok(res));
  }
}

@Profile({"demo","campus"})
@RestController
@RequestMapping("/api/v1")
class ChannelApi {
  final Db db;
  final Funds f;
  final Common c;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  CampusIdentity campus;
  final MockChannel g;
  final Cancellation x;

  ChannelApi(Db db, Funds f, Common c, MockChannel g, Cancellation x) {
    this.db = db;
    this.f = f;
    this.c = c;
    this.g = g;
    this.x = x;
  }

  @GetMapping("/admin/trade-cases")
  Row cases(@RequestHeader("Authorization") String auth) {
    long uid=c.user(auth);
    permit(c.admin(uid));
    return Api.ok(db.list("select * from demo_complaint order by complaintId desc").stream()
        .map(r -> presentCase(r, uid)).toList());
  }

  @GetMapping("/demo/trades/{id}/cases")
  Row history(@RequestHeader("Authorization") String auth, @PathVariable long id) {
    db.member(db.one("select * from trade where tradeId=?", id), c.user(auth));
    return Api.ok(db.list("select * from demo_complaint where tradeId=? order by complaintId desc", id)
        .stream().map(r -> presentCase(r, null)).toList());
  }

  private Row presentCase(Row r, Long reviewer) {
    long id = r.n("tradeId");
    Row t = db.one("select * from trade where tradeId=?", id);
    Row q = db.request(id);
    r.put("history", ItemService.read(r.s("history")));
    r.put("orderStatus", t.s("status"));
    r.put("handover", ItemService.read(Objects.toString(t.get("handoverImages"), "[]")));
    List<String> choices = new ArrayList<>();
    r.put("choices", choices);
    Row latest = x.cases.current(id, r.s("kind"));
    if (latest.n("complaintId") != r.n("complaintId")) return r;
    boolean fact = r.is("kind", "交付核查");
    if (t.is("status","取消处理中") && q != null) {
      Row ctx = q.sub("processContext");
      if ((fact && ctx.is("factId", r.s("complaintId"))) ||
          (!fact && ctx.is("complaintId", r.s("complaintId")))) {
        r.put("requestId", q.get("requestId"));
        r.put("applicant", q.get("applicantHandoverStatus"));
        r.put("responder", q.get("responderHandoverStatus"));
        r.put("proof", ctx.get("returnImages"));
        r.put("review", ctx.s("review"));
        if (reviewer == null) return r;
        if (fact && !ctx.containsKey("delivery")) choices.addAll(List.of("交付已核实", "交付未发生", "交付待补证"));
        if (!fact && q.is("confirmationStatus","已同意") && !ctx.containsKey("returnConfirmed")
            && !ctx.containsKey("neverDelivered")) {
          if (t.get("firstHandoverSubmitTime")==null && t.get("handoverImages")==null)
            choices.add("核实从未交付");
          if (ctx.containsKey("returnTime") && ctx.is("review","退货核实","补充证据","申请复核")
              && (!ctx.is("review","申请复核") || reviewer != ctx.n("reviewer"))) {
            choices.add("确认退回");
            if (!ctx.is("review","申请复核")) choices.add("暂未证实");
            if (ctx.is("review","申请复核")) choices.add("最终未退回");
          }
        }
      }
    } else if (reviewer != null && !fact && f.op(id,"release")==null) {
      if (t.is("status","异议处理中") && db.find("select tradeId from trade_dispute_request where tradeId=? and complaintId=? and unresolved=1",id,r.n("complaintId"))!=null) {
        if (r.is("status","待核实")) choices.add("受理");
        else choices.addAll(List.of("继续履约","协商取消"));
      }
    }
    return r;
  }

  @PostMapping("/demo/scenario")
  Row scenario(@RequestHeader("Authorization") String auth, @RequestBody Row b) {
    if (campus!=null) throw new Fault(403,"联调环境已停用演示场景和模拟回调");
    permit(c.admin(c.user(auth)));
    check(b.is("result", "FAILED", "UNKNOWN", "SUCCESS"));
    g.next.put(b.need("action"), b.s("result"));
    return row("mock", true);
  }

  // Only the demo adapter can create channel facts. A callback never supplies trusted amounts or
  // state.
  @PostMapping("/demo/resolve")
  Row resolve(@RequestHeader("Authorization") String auth, @RequestBody Row b) {
    if (campus!=null) throw new Fault(403,"联调环境已停用演示场景和模拟回调");
    permit(c.admin(c.user(auth)));
    String op = b.need("operationId");
    Row r = g.query(op);
    check(r != null && b.is("result", "FAILED", "SUCCESS", "NOT_DEBITED"));
    if (b.is("result", "NOT_DEBITED"))
      check(
          db.one("select * from payment_operation where operationId=?", op).is("action", "collect")
              && !b.is("extra", "true"));
    if (b.is("extra", "true")) {
      check(
          db.one("select * from payment_operation where operationId=?", op).is("action", "collect")
              && r.is("result", "SUCCESS"));
      check(b.is("result", "SUCCESS"));
      r.put("ref", b.need("providerRef"));
      r.put("result", "SUCCESS");
      db.j.update(
          "insert into demo_channel values(?,?) on duplicate key update operationId=operationId",
          hash(op + r.s("ref")),
          json(r));
    } else {
      check(r.is("result", "UNKNOWN"));
      r.put("result", b.s("result"));
      r.put("created", b.getOrDefault("paidTime", db.now().toString()));
      db.update(
          "update demo_channel set result=? where operationId=? and result->>'$.result'='UNKNOWN'",
          json(r),
          op);
    }
    if (db.find("select operationId from payment_operation where operationId=?", op) == null)
      return Api.ok(row("mock", true, "operationId", op, "result", b.s("result")));
    return callback(auth, b);
  }

  @PostMapping("/payments/callback")
  Row callback(@RequestHeader("Authorization") String auth, @RequestBody Row b) {
    if (campus!=null) throw new Fault(403,"联调环境已停用演示场景和模拟回调");
    permit(c.admin(c.user(auth)));
    String op = b.need("operationId");
    Row a = db.one("select * from payment_operation where operationId=?", op);
    Row r = g.query(b.is("extra", "true") ? hash(op + b.need("providerRef")) : op);
    check(
        r != null
            && op.equals(r.s("operationId"))
            && (!b.is("extra", "true") || a.is("action", "collect")));
    if (b.is("extra", "true")) f.apply(a, g.query(op));
    f.apply(a, r);
    x.advance(a.n("tradeId"));
    return Api.ok(row("mock", true, "operationId", op));
  }
}
