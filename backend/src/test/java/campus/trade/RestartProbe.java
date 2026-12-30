package campus.trade;

import static campus.trade.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** Run with test classpath on an isolated demo database. Each stage needs its own JVM. */
public class RestartProbe {
  public static void main(String[] args) throws Exception {
    String step = args[0];
    var path = Path.of(args[1]);
    var ctx =
        new SpringApplicationBuilder(Market.class)
            .profiles("demo")
            .web(WebApplicationType.NONE)
            .run("--trade.jobs=" + step.equals("verify"));
    TradeTest fixture = new TradeTest();
    for (var field : TradeTest.class.getDeclaredFields())
      if (field.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class)
          && java.util.Set.of("db", "items", "channel", "trades", "intents", "cs")
              .contains(field.getName())) field.set(fixture, ctx.getBean(field.getType()));
    Db db = fixture.db;
    MockChannel channel = fixture.channel;
    TradeService svc = fixture.trades;
    long pid = ProcessHandle.current().pid();
    if (step.equals("verify")) {
      Row saved = parse(Files.readString(path));
      assertNotEquals(pid, saved.n("pid"));
      for (int i = 0; i < 40; i++) {
        if (db.find(
                "select messageId from conversation_message where content->'$.linkAttempts.current'"
                    + " is not null")
            == null) break;
        Thread.sleep(500);
      }
      for (String k : java.util.List.of("generated", "committed", "voiding")) {
        Row attempt = saved.sub(k);
        long mid = attempt.sub("input").n("confirmedMessageId");
        Row r = channel.query(attempt.s("operationId"));
        assertEquals(k.equals("voiding") ? "VOID" : "SUCCESS", r.s("result"));
        assertEquals(saved.s(k + "Ref"), r.s("ref"));
        var rows = db.list("select tradeId from trade where confirmedMessageId=?", mid);
        if (k.equals("voiding")) {
          assertTrue(rows.isEmpty());
          assertNull(
              db.find(
                  "select listingId from sale_listing where lockedByTradeId=?",
                  attempt.n("tradeId")));
        } else {
          long id = attempt.n("tradeId");
          assertEquals(1, rows.size());
          assertEquals(id, rows.get(0).n("tradeId"));
          assertTrue(db.payment(id).s("paymentLink").endsWith(r.need("ref")));
          assertEquals(id, svc.create(101, attempt.sub("input"), true).n("tradeId"));
          assertEquals(id, db.lock(attempt.sub("input").n("itemId")).n("lockedByTradeId"));
        }
        System.out.println("verified " + k + " pid=" + pid);
      }
      ctx.close();
      return;
    }
    Row out = row("pid", pid);
    for (String k : java.util.List.of("committed", "voiding", "generated")) {
      long item = fixture.product().n("itemId");
      Row b = fixture.plan(item, 102, "线上");
      Row a = db.tx.execute(s -> svc.prepare(101, b, true, null));
      Row r = channel.generateLink(a);
      if (k.equals("committed")) db.tx.execute(s -> svc.prepare(101, b, true, r));
      if (k.equals("voiding")) {
        db.tx.execute(s -> fixture.items.write(101, item, "withdraw", row("contentVersion", 1)));
        channel.next.put("void", "UNKNOWN");
        assertThrows(Fault.class, () -> svc.resume(a));
      }
      out.put(k, parse(json(a)));
      out.put(k + "Ref", r.need("ref"));
    }
    Files.writeString(path, json(out));
    System.out.println("halt after channel and database checkpoints pid=" + pid);
    System.out.flush();
    Runtime.getRuntime().halt(83);
  }
}
