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

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
    name = "trade.jobs",
    matchIfMissing = true)
class Recovery {
  @org.springframework.beans.factory.annotation.Autowired Cancellation cancel;
  @org.springframework.beans.factory.annotation.Autowired DisputeRequests requests;
  final Db d;
  final TradeService t;
  final Funds f;
  final Fulfillment h;

  Recovery(Db d, TradeService t, Funds f, Fulfillment h) {
    this.d = d;
    this.t = t;
    this.f = f;
    this.h = h;
  }

  void each(List<Row> rows, java.util.function.Consumer<Row> op) {
    for (Row r : rows)
      try {
        op.accept(r);
      } catch (RuntimeException e) {
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("续办失败 {}", e.getClass().getSimpleName());
      }
  }

  @Scheduled(fixedDelay = 15000)
  void retryDisputes() { requests.recover(); }

  @Scheduled(fixedDelay = 15000)
  void run() {
    each(
        d.list(
            "select content->'$.linkAttempts.current' attempt from conversation_message where"
                + " content->'$.linkAttempts.current' is not null"),
        r -> t.resume(r.sub("attempt")));
    each(
        d.list("select operationId from payment_operation where context->>'$.applied'='false'"),
        r -> f.execute(r.s("operationId")));
    each(
        d.list(
            "select tradeId from pending_payment where paymentStatus='待付款' and expireTime<=?",
            d.now()),
        r -> f.expire(r.n("tradeId")));
    each(
        d.list("select tradeId from trade where status='待确认收货' and inspectionPausedAt is null and inspectionDeadline<=? and not exists (select 1 from trade_dispute_request r where r.tradeId=trade.tradeId and r.unresolved=1)", d.now()),
        r -> h.receipt(null, r.n("tradeId")));
    each(
        d.list("select tradeId from trade where status='取消处理中'"),
        r -> cancel.advance(r.n("tradeId")));
  }
}
