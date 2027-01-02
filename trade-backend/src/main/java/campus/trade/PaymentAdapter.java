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

interface PaymentAdapter {
  Row generateLink(Row input);

  Row invalidateLink(Row input);

  Row collectPayment(Row input);

  Row settleToSeller(Row input);

  Row refundToBuyer(Row input);

  Row query(String op);

  // Only an authoritative negative result that fences later dispatch is definitive.
  Row excludeUnsent(Row input);
}

@Profile({"demo","campus"})
@Component
class MockChannel implements PaymentAdapter {
  final Db db;

  MockChannel(Db db) {
    this.db = db;
  }

  final Map<String, String> next = new ConcurrentHashMap<>();

  public Row query(String op) {
    Row r = db.find("select result from demo_channel where operationId=?", op);
    return r == null ? null : r.sub("result");
  }

  private Row issue(Row a, String type) {
    if (org.springframework.transaction.support.TransactionSynchronizationManager
        .isActualTransactionActive()) throw new IllegalStateException("外部调用持有事务");
    return issueLocal(a, type);
  }

  private Row issueLocal(Row a, String type) {
    String op = a.need("operationId");
    Row old = query(op);
    if (old != null && !old.is("result", "FAILED")) return old;
    String result = Optional.ofNullable(next.remove(type)).orElse("SUCCESS");
    Row r =
        row(
            "operationId",
            op,
            "ref",
            UUID.randomUUID().toString(),
            "result",
            result,
            "created",
            db.now().toString(),
            "mock",
            true,
            "amountFen",
            a.get("amountFen"));
    if (old == null)
      db.j.update(
          "insert into demo_channel values(?,?) on duplicate key update operationId=operationId",
          op,
          json(r));
    else if (!type.equals("collect"))
      db.j.update(
          "update demo_channel set result=? where operationId=? and result->>'$.result'='FAILED'",
          json(r),
          op);
    return query(op);
  }

  public Row generateLink(Row a) {
    return issue(a, "link");
  }

  public Row invalidateLink(Row a) {
    if (next.remove("void") != null) return row("result", "UNKNOWN");
    db.j.update(
        "update demo_channel set result=json_set(result,'$.result','VOID') where operationId=? and"
            + " result->>'$.ref'=?",
        a.need("operationId"),
        a.need("ref"));
    return query(a.s("operationId"));
  }

  public Row excludeUnsent(Row a) {
    a.put("result", "NOT_DEBITED");
    db.j.update(
        "insert into demo_channel values(?,?) on duplicate key update operationId=operationId",
        a.need("operationId"),
        json(a));
    return query(a.s("operationId"));
  }

  public Row collectPayment(Row a) {
    // Only the local demo channel shares the database. Serialize the mock debit
    // with a cancellation that commits after the worker's initial query.
    return db.tx.execute(
        s -> {
          Row order = db.order(a.n("tradeId")), p = db.payment(a.n("tradeId"));
          if (!order.is("status", "待付款") || !db.now().isBefore(p.time("expireTime"))) {
            a.put("created", db.now().toString());
            a.put("ref", a.need("operationId"));
            return excludeUnsent(a);
          }
          return issueLocal(a, "collect");
        });
  }

  public Row settleToSeller(Row a) {
    return issue(a, "release");
  }

  public Row refundToBuyer(Row a) {
    return issue(a, "refund");
  }
}
