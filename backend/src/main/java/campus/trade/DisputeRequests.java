package campus.trade;

import static campus.trade.Db.*;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.scheduling.annotation.Async;

// The request row is also the durable work item. Never wait for the platform under a trade lock.
@Service
class DisputeRequests {
  final Db db;
  final Cases cases;
  final org.springframework.context.ApplicationEventPublisher events;

  DisputeRequests(Db db, Cases cases, org.springframework.context.ApplicationEventPublisher events) {
    this.db = db;
    this.cases = cases;
    this.events = events;
  }

  record Registered(String key) {}

  static boolean pending(Db db, long trade) {
    return db.find("select disputeRequestId from trade_dispute_request where tradeId=? and unresolved=1 limit 1",trade)!=null;
  }

  Row register(long trade, Row event, LocalDateTime now) {
    String key = java.util.UUID.randomUUID().toString();
    event.put("disputeRequestId", key);
    event.put("time",now.toString());
    db.update("insert into trade_dispute_request(disputeRequestId,tradeId,inspectionPausedAt,progress,application,retryAt) values(?,?,?,'待建案',?,?)",
        key, trade, now, json(event), now);
    db.update("update trade set inspectionPausedAt=?,status='异议处理中' where tradeId=?",now,trade);
    events.publishEvent(new Registered(key));
    return row("tradeId",trade,"disputeRequestId",key,"progress","待建案","inspectionPausedAt", java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(now));
  }

  @Async
  @TransactionalEventListener
  public void submitted(Registered event) {
    // A failed immediate delivery must not be reported as a failed business submission.
    try {
      dispatch(event.key());
    } catch (RuntimeException ex) {
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("登记任务留待扫描 {}",event.key());
    }
  }

  void recover() {
    for (Row r : db.list("select disputeRequestId from trade_dispute_request where progress='待建案' and retryAt<=? and unresolved=1 order by retryAt limit 50",db.now()))
      dispatch(r.need("disputeRequestId"));
  }

  void dispatch(String key) {
    Row r=db.find("select * from trade_dispute_request where disputeRequestId=? and unresolved=1 and complaintId is null",key);
    if(r==null) return;
    try {
      long cid=cases.openOnce(key,r.n("tradeId"),r.sub("application"));
      check(cid>0);
      db.j.update("update trade_dispute_request set progress='已关联',complaintId=?,retryAt=null where disputeRequestId=? and complaintId is null and unresolved=1",cid,key);
    } catch(RuntimeException ex) {
      db.j.update("update trade_dispute_request set attempts=attempts+1,retryAt=? where disputeRequestId=? and complaintId is null",db.now().plusSeconds(15),key);
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("待重试建案 {} {}", key,ex.getClass().getSimpleName());
    }
  }
}
