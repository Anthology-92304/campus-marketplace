package campus.trade;

import static campus.trade.Db.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

// Execute each stage in a separate JVM on the same isolated demo database.
public class DisputeRestartProbe {
  public static void main(String[] args) throws Exception {
    String step=args[0];
    Path marker=Path.of(args[1]);
    try(var context=new SpringApplicationBuilder(Market.class).profiles("demo")
        .web(WebApplicationType.NONE).run("--trade.jobs=false")){
      TradeTest fixture=new TradeTest();
      for(var field:TradeTest.class.getDeclaredFields())
        if(field.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class)
            && java.util.Set.of("db","items","channel","trades","intents","cs","funds","h","demo","disputes").contains(field.getName()))
          field.set(fixture,context.getBean(field.getType()));
      Db db=fixture.db;
      Cases platform=context.getBean(Cases.class);
      if(!step.equals("verify")){
        long tid=fixture.deliver(true);
        // Suppress the immediate event for deterministic crash injection. The database work is real.
        DisputeRequests worker=new DisputeRequests(db,platform,event->{});
        var business=new Disputes(db,platform,context.getBean(Cancellation.class),fixture.funds,fixture.demo);
        business.requests=worker;
        Row proof=row("operation","提交异议","note","凭证","images",java.util.List.of(fixture.proofRef(102)));
        Row registration=db.write(102,"probe-"+tid,"disputes"+tid,proof,()->business.process(102,tid,proof,false));
        String key=registration.need("disputeRequestId");
        assertTrue(DisputeRequests.pending(db,tid));
        assertThrows(Fault.class,()->fixture.h.receipt(102L,tid));
        if(step.equals("lost")) platform.openOnce(key,tid,db.one("select * from trade_dispute_request where tradeId=?",tid).sub("application"));
        else if(step.equals("failure")){
          Cases unavailable=org.mockito.Mockito.mock(Cases.class);
          org.mockito.Mockito.when(unavailable.openOnce(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("offline"));
          new DisputeRequests(db,unavailable,event->{}).dispatch(key);
          assertEquals(1,db.one("select * from trade_dispute_request where disputeRequestId=?",key).n("attempts"));
        }else assertEquals("before",step);
        assertEquals("异议处理中",db.order(tid).s("status"));
        assertNull(fixture.funds.op(tid,"release"));
        assertNull(db.one("select * from trade_dispute_request where disputeRequestId=?",key).get("complaintId"));
        Files.writeString(marker,key);
        System.out.println(step+" committed "+key+" JVM "+ProcessHandle.current().pid());
        Runtime.getRuntime().halt(83);
      }
      String key=Files.readString(marker);
      DisputeRequests worker=context.getBean(DisputeRequests.class);
      Row record=db.one("select * from trade_dispute_request where disputeRequestId=?",key);
      if(record.time("retryAt").isAfter(db.now())) Thread.sleep(15500);
      worker.recover();
      worker.dispatch(key);
      Row updated=db.one("select * from trade_dispute_request where disputeRequestId=?",key);
      long tid=record.n("tradeId");
      assertEquals(1,db.list("select * from demo_complaint where tradeId=?",tid).size());
      assertEquals(platform.current(tid,"履约异议").n("complaintId"),updated.n("complaintId"));
      assertEquals("异议处理中",db.order(tid).s("status"));
      assertEquals(record.time("inspectionPausedAt"),db.order(tid).time("inspectionPausedAt"));
      assertNull(fixture.funds.op(tid,"release"));
      System.out.println("verified "+key+" one complaint "+updated.n("complaintId")+" JVM "+ProcessHandle.current().pid());
    }
  }
}