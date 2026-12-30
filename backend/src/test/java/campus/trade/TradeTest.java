package campus.trade;

import static campus.trade.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;

@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@org.springframework.boot.test.context.SpringBootTest(
    properties = {"spring.profiles.active=demo", "trade.jobs=false"})
class TradeTest {
  @Autowired Db db;

  @Test
  void schema() {
    assertEquals(2, db.list("select * from demo_user where admin=1").size());
    assertEquals(6, db.list("select * from demo_user").size());
    assertNotNull(db.one("show create table payment_operation"));
  }

  @Autowired ItemService items;

  Row product() {
    String ref = "img" + id();
    db.update("insert into demo_file values(?,101,'png',?)", ref, new byte[] {1});
    Row i =
        db.tx.execute(
            s ->
                items.write(
                    101,
                    0,
                    "edit",
                    row(
                        "name",
                        "教材",
                        "description",
                        "课本",
                        "category",
                        "学习资料",
                        "conditionLevel",
                        "全新",
                        "images",
                        java.util.List.of(ref),
                        "orderAcceptanceMode",
                        "排队接单",
                        "originalPrice",
                        "38.00")));
    db.tx.execute(
        s -> items.write(105, i.n("itemId"), "review", row("contentVersion", 1, "approve", true)));
    return i;
  }

  @Test
  void publish() {
    long id = product().n("itemId");
    assertEquals("38.00", items.detail(id).s("originalPrice"));
    assertThrows(
        Fault.class,
        () -> db.tx.execute(s -> items.write(102, id, "delete", row("contentVersion", 1))));
    db.tx.execute(s -> items.write(101, id, "edit", row("contentVersion", 1, "originalPrice", 30)));
    assertThrows(Fault.class, () -> items.detail(id));
  }

  @Autowired IntentService intents;
  @Autowired ConversationService cs;

  Row plan(long item, long buyer, String method) {
    long c = db.tx.execute(s -> intents.open(buyer, row("itemId", item))).n("conversationId");
    long m =
        db.tx
            .execute(
                s ->
                    cs.send(
                        101,
                        c,
                        row(
                            "type",
                            "plan",
                            "price",
                            "35",
                            "paymentMethod",
                            method,
                            "location",
                            "校门",
                            "time",
                            "明天")))
            .n("messageId");
    Row r = db.tx.execute(s -> cs.send(buyer, c, row("type", "confirm", "messageId", m)));
    r.put("conversationId", c);
    r.put("itemId", item);
    return r;
  }

  @Test
  void queue() {
    long i = product().n("itemId");
    Row a = db.tx.execute(s -> intents.submit(102, row("itemId", i)));
    db.tx.execute(s -> intents.handle(101, a.n("intentId"), "accept", new Row()));
    assertThrows(Fault.class, () -> plan(i, 103, "线上"));
    db.tx.execute(s -> intents.handle(102, a.n("intentId"), "withdraw", new Row()));
    assertNotNull(plan(i, 103, "线上"));
  }

  @Autowired TradeService trades;
  @Autowired Funds funds;
  @Autowired MockChannel channel;

  Row order(boolean online) {
    Row b = plan(product().n("itemId"), 102, online ? "线上" : "线下");
    Row t = trades.create(online ? 101 : 102, b, online);
    assertEquals(t.n("tradeId"), trades.create(online ? 101 : 102, b, online).n("tradeId"));
    return t;
  }

  Row pay(Row t) {
    return funds.collect(102, t.n("tradeId"), t.s("paymentLink").split("=")[1]);
  }

  @Test
  void payment() {
    Row t = order(true);
    assertEquals("SUCCESS", pay(t).s("result"));
    assertEquals("待交接", db.order(t.n("tradeId")).s("status"));
    Row f = order(true);
    channel.next.put("collect", "FAILED");
    pay(f);
    assertEquals("已关闭", db.order(f.n("tradeId")).s("status"));
  }

  @Autowired Fulfillment h;

  Row proof() {
    String ref = "proof" + id();
    db.update("insert into demo_file values(?,101,'png',?)", ref, new byte[] {1});
    return row(
        "actualHandoverTime",
        "2026-12-20T11:00:00+08:00",
        "actualHandoverLocation",
        "校门",
        "handoverImages",
        java.util.List.of(ref));
  }

  long deliver(boolean online) {
    Row t = order(online);
    if (online) pay(t);
    long id = t.n("tradeId");
    Row b = proof();
    db.tx.execute(s -> h.handover(101, id, b));
    return id;
  }

  @Test
  void delivery() {
    long off = deliver(false);
    assertEquals("已完成", db.order(off).s("status"));
    assertNull(db.payment(off));
    long id = deliver(true);
    Row t = db.order(id);
    assertEquals(t.time("firstHandoverSubmitTime").plusHours(72), t.time("inspectionDeadline"));
    db.tx.execute(s -> h.handover(101, id, proof()));
    assertEquals(t.time("inspectionDeadline"), db.order(id).time("inspectionDeadline"));
    channel.next.put("release", "FAILED");
    h.receipt(102L, id);
    assertEquals("待确认收货", db.order(id).s("status"));
    funds.execute(funds.op(id, "release").s("operationId"));
    assertEquals("已完成", db.order(id).s("status"));
  }

  @Autowired Cancellation x;
  @Autowired Disputes disputes;

  long request(long id, String hand) {
    return db.tx
        .execute(s -> x.submit(102, id, row("reason", "离校", "handoverStatus", hand)))
        .n("requestId");
  }

  void reply(long id, long req, String hand, String decision) {
    db.tx.execute(s -> x.reply(101, req, row("decision", decision, "handoverStatus", hand)));
    x.advance(id);
  }

  @Test
  void cancellation() {
    for (int scenario = 0; scenario < 3; scenario++) {
      Row t = order(scenario != 2);
      long id = t.n("tradeId");
      if (scenario == 1) pay(t);
      long rid = request(id, "未交付");
      reply(id, rid, "未交付", "同意");
      if (scenario == 2) {
        db.tx.execute(s -> x.proof(101, id, "cleared", row("requestId", rid)));
        x.advance(id);
      }
      assertEquals("已取消", db.order(id).s("status"));
      assertEquals(
          "在售",
          db.one(
                  "select saleStatus from sale_listing where listingId=?",
                  db.order(id).n("listingId"))
              .s("saleStatus"));
    }
  }

  String proofRef(long who) {
    String r = "e" + id();
    db.update("insert into demo_file values(?,?, 'png',?)", r, who, new byte[] {1});
    return r;
  }

  Row dispute(long id, String op, long cid, long req, boolean admin) {
    return db.tx.execute(
        s ->
            disputes.process(
                admin ? 105 : 102,
                id,
                row(
                    "images",
                    java.util.List.of(proofRef(admin ? 105 : 102)),
                    "note",
                    "说明",
                    "complaintId",
                    cid,
                    "requestId",
                    req,
                    "operation",
                    op),
                admin));
  }

  @Test
  void returns() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    assertThrows(Fault.class, () -> h.receipt(102L, id));
    dispute(id, "协商取消", cid, 0, true);
    long rid = request(id, "已交付");
    reply(id, rid, "已交付", "同意");
    String ref = "r" + id;
    db.update("insert into demo_file values(?,102,'png',?)", ref, new byte[] {1});
    db.tx.execute(
        s ->
            x.proof(
                102,
                id,
                "return-proof",
                row(
                    "requestId",
                    rid,
                    "returnTime",
                    "2026-12-25T12:00:00+08:00",
                    "returnImages",
                    java.util.List.of(ref))));
    x.advance(id);
    assertNull(funds.op(id, "refund"));
    db.tx.execute(s -> x.proof(101, id, "return-confirmation", row("requestId", rid)));
    channel.next.put("refund", "FAILED");
    x.advance(id);
    assertEquals("取消处理中", db.order(id).s("status"));
    funds.execute(funds.op(id, "refund").s("operationId"));
    assertEquals("已取消", db.order(id).s("status"));
    assertEquals("已支付", db.payment(id).s("paymentStatus"));
  }

  @Autowired org.springframework.test.web.servlet.MockMvc mvc;
  @Autowired Demo demo;

  @Test
  void http() throws Exception {

    String token = demo.login(103).s("token");
    Row t = order(true);
    assertEquals(
        403,
        mvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/trades/" + t.n("tradeId"))
                    .header("Authorization", token))
            .andReturn()
            .getResponse()
            .getStatus());
    assertEquals(
        200,
        mvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/items")
                    .param("keyword", "教材")
                    .param("sort", "asc"))
            .andReturn()
            .getResponse()
            .getStatus());
  }

  int race(Runnable a, Runnable b) throws Exception {
    var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
    var barrier = new java.util.concurrent.CyclicBarrier(2);
    try {
      var results =
          executor.invokeAll(
              java.util.List.of(task(a, barrier), task(b, barrier)),
              15,
              java.util.concurrent.TimeUnit.SECONDS);
      return results.get(0).get() + results.get(1).get();
    } finally {
      executor.shutdownNow();
    }
  }

  java.util.concurrent.Callable<Integer> task(
      Runnable job, java.util.concurrent.CyclicBarrier barrier) {
    return () -> {
      barrier.await();
      try {
        job.run();
        return 1;
      } catch (Fault conflict) {
        assertTrue(conflict.status == 409 || conflict.status == 404);
        return 0;
      }
    };
  }

  @Test
  void simultaneousQueue() throws Exception {
    long item = product().n("itemId");
    Runnable submit = () -> db.tx.execute(s -> intents.submit(102, row("itemId", item)));
    assertEquals(2, race(submit, submit));
    var q = db.list(IntentService.ACTIVE, db.lock(item).n("listingId"));
    assertEquals(1, q.size());
    long id = q.get(0).n("intentId");
    Runnable accept = () -> db.tx.execute(s -> intents.handle(101, id, "accept", new Row()));
    assertEquals(1, race(accept, accept));
    assertEquals(
        "已拒绝",
        db.tx.execute(s -> intents.handle(101, id, "reject", row("reason", "不合适"))).s("status"));
  }

  @Test
  void doubleOrder() throws Exception {
    long i = product().n("itemId");
    Row a = plan(i, 102, "线上"), b = plan(i, 103, "线上");
    assertEquals(1, race(() -> trades.create(101, a, true), () -> trades.create(101, b, true)));
    long tid = db.lock(i).n("lockedByTradeId");
    assertEquals("待付款", db.order(tid).s("status"));
    Row c = plan(product().n("itemId"), 102, "线上");
    assertEquals(2, race(() -> trades.create(101, c, true), () -> trades.create(101, c, true)));
    assertEquals(
        1,
        db.list("select tradeId from trade where confirmedMessageId=?", c.n("confirmedMessageId"))
            .size());
  }

  @Test
  void bothCancel() throws Exception {
    long id = order(true).n("tradeId");
    assertEquals(
        1,
        race(
            () -> request(id, "未交付"),
            () ->
                db.tx.execute(
                    s -> x.submit(101, id, row("reason", "离校", "handoverStatus", "未交付")))));
    assertEquals(1, db.list("select * from trade_cancellation where tradeId=?", id).size());
  }

  @Test
  void autoAndManual() throws Exception {
    long id = deliver(true);
    db.update("update trade set inspectionDeadline=? where tradeId=?", db.now(), id);
    assertTrue(race(() -> h.receipt(102L, id), () -> h.receipt(null, id)) >= 1);
    assertEquals(
        1,
        db.list("select * from payment_operation where tradeId=? and action='release'", id).size());
    assertEquals("已完成", db.order(id).s("status"));
  }

  @Test
  void paymentDuringReply() throws Exception {
    for (String choice : new String[] {"同意", "拒绝"}) {
      Row t = order(true);
      long id = t.n("tradeId");
      channel.next.put("collect", "UNKNOWN");
      Row a = pay(t);
      long req = request(id, "未交付");
      assertThrows(Fault.class, () -> pay(t));
      Row known = channel.query(a.s("operationId"));
      known.put("result", "SUCCESS");
      Row op = funds.op(id, "collect");
      assertEquals(
          2,
          race(
              () -> reply(id, req, "未交付", choice),
              () -> {
                funds.apply(op, known);
                x.advance(id);
              }));
      x.advance(id);
      assertEquals(choice.equals("同意") ? "已取消" : "待交接", db.order(id).s("status"));
    }
  }

  @Test
  void unknownRejected() {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    pay(t);
    reply(id, request(id, "未交付"), "未交付", "拒绝");
    assertEquals("取消处理中", db.order(id).s("status"));
    assertThrows(Fault.class, () -> pay(t));
    assertThrows(Fault.class, () -> request(id, "未交付"));
  }

  @Test
  void late() throws Exception {
    Row t = order(true);
    long id = t.n("tradeId");
    Row order = db.order(id);
    long i = order.sub("itemSnapshot").n("itemId");
    String key =
        db.tx.execute(
            s -> funds.register(order, "collect", row("source", t.n("pendingPaymentId"))));
    Row op = funds.op(id, "collect");
    Row result =
        row(
            "operationId",
            key,
            "amountFen",
            3500,
            "result",
            "SUCCESS",
            "ref",
            "late" + id,
            "created",
            db.now().plusHours(25).toString());
    funds.apply(op, result);
    assertEquals("已关闭", db.order(id).s("status"));
    db.tx.execute(
        s ->
            cs.send(
                102,
                order.n("conversationId"),
                row("type", "text", "text", "重新购买", "renew", true)));
    Row b = plan(i, 102, "线上");
    assertEquals(
        2,
        race(
            () -> trades.create(101, b, true),
            () -> funds.execute(funds.op(id, "independent").s("operationId"))));
    assertEquals("已锁定", db.lock(i).s("saleStatus"));
    assertNotEquals(id, db.lock(i).n("lockedByTradeId"));
  }

  @Test
  void resumeAfterLocalRollback() {
    Row t = order(true);
    long id = t.n("tradeId");
    String key =
        db.tx.execute(
            s -> funds.register(db.order(id), "collect", row("source", t.n("pendingPaymentId"))));
    // Inject an owner mismatch after the channel has committed. The entire local result must roll
    // back.
    db.update(
        "update sale_listing set saleStatus='在售',lockedByTradeId=null where lockedByTradeId=?", id);
    assertThrows(Fault.class, () -> funds.execute(key));
    assertEquals("待付款", db.payment(id).s("paymentStatus"));
    assertEquals("false", funds.op(id, "collect").sub("context").s("applied"));
    String ref = channel.query(key).need("ref");
    db.update(
        "update sale_listing set saleStatus='已锁定',lockedByTradeId=? where listingId=?",
        id,
        db.order(id).n("listingId"));
    funds.execute(key);
    assertEquals(ref, funds.op(id, "collect").need("providerRef"));
    assertEquals("待交接", db.order(id).s("status"));
  }

  @Test
  void failedThenDebited() {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "FAILED");
    Row a = pay(t);
    Row op = funds.op(id, "collect"), r = channel.query(a.s("operationId"));
    assertEquals("已关闭", db.order(id).s("status"));
    r.put("result", "SUCCESS");
    funds.apply(op, r);
    funds.apply(op, r);
    funds.execute(funds.op(id, "independent").need("operationId"));
    assertEquals("支付失败", db.payment(id).s("paymentStatus"));
    assertEquals("已关闭", db.order(id).s("status"));
    assertEquals(
        1,
        db.list(
                "select operationId from payment_operation where tradeId=? and"
                    + " action='independent'",
                id)
            .size());
  }

  @Test
  void extra() {
    long id = deliver(true);
    Row op = funds.op(id, "collect"), r = channel.query(op.s("operationId"));
    var before = db.order(id);
    r.put("ref", "extra" + id);
    funds.apply(op, r);
    funds.apply(op, r);
    String key = funds.op(id, "independent").s("operationId");
    funds.execute(key);
    funds.execute(key);
    assertEquals(
        1,
        db.list("select * from payment_operation where action='independent' and tradeId=?", id)
            .size());
    assertEquals(before.get("inspectionDeadline"), db.order(id).get("inspectionDeadline"));
    assertEquals("待确认收货", db.order(id).s("status"));
    h.receipt(102L, id);
    funds.apply(op, channel.query(op.s("operationId")));
    assertEquals("已完成", db.order(id).s("status"));
  }

  @Test
  void recovery() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上"), a = db.tx.execute(s -> trades.prepare(101, b, true, null));
    channel.generateLink(a);
    db.tx.execute(s -> items.write(101, i, "withdraw", row("contentVersion", 1)));
    channel.next.put("void", "UNKNOWN");
    assertThrows(Fault.class, () -> trades.resume(a));
    assertThrows(Fault.class, () -> trades.resume(a));
    assertEquals("VOID", channel.query(a.s("operationId")).s("result"));
  }

  @Test
  void expiryAndCallback() throws Exception {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    Row a = pay(t), r = channel.query(a.s("operationId")), op = funds.op(id, "collect");
    r.put("result", "SUCCESS");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    race(() -> funds.expire(id), () -> funds.apply(op, r));
    assertEquals("待交接", db.order(id).s("status"));
    r.put("result", "FAILED");
    funds.apply(op, r);
    assertEquals("已支付", db.payment(id).s("paymentStatus"));
    long unpaid = order(true).n("tradeId");
    request(unpaid, "未交付");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), unpaid);
    funds.expire(unpaid);
    assertEquals("已关闭", db.order(unpaid).s("status"));
    assertEquals("已超时", db.payment(unpaid).s("paymentStatus"));
  }

  @Test
  void resumeInspection() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    var original = db.order(id).time("inspectionDeadline");
    db.update(
        "update trade set inspectionPausedAt=date_sub(inspectionPausedAt,interval 2 hour) where"
            + " tradeId=?",
        id);
    dispute(id, "继续履约", cid, 0, true);
    assertTrue(!db.order(id).time("inspectionDeadline").isBefore(original.plusHours(2)));
  }

  @Test
  void reviewDifferentAdministratorAndRequest() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    dispute(id, "协商取消", cid, 0, true);
    long rid = request(id, "已交付");
    reply(id, rid, "已交付", "同意");
    String ref = "proof" + id;
    db.update("insert into demo_file values(?,102,'png',?)", ref, new byte[] {1});
    db.tx.execute(
        s ->
            x.proof(
                102,
                id,
                "return-proof",
                row(
                    "requestId",
                    rid,
                    "returnTime",
                    "2026-12-25T12:00:00+08:00",
                    "returnImages",
                    java.util.List.of(ref))));
    dispute(id, "退货核实", cid, rid, false);
    dispute(id, "暂未证实", cid, rid, true);
    dispute(id, "申请复核", cid, rid, false);
    assertThrows(Fault.class, () -> dispute(id, "最终未退回", cid, rid, true));
    db.tx.execute(
        s ->
            disputes.process(
                106,
                id,
                row(
                    "note",
                    "核验案件记录及原退货凭证",
                    "complaintId",
                    cid,
                    "requestId",
                    rid,
                    "operation",
                    "最终未退回"),
                true));
    x.advance(id);
    assertEquals("异议处理中", db.order(id).s("status"));
    assertNull(funds.op(id, "refund"));
    dispute(id, "协商取消", cid, rid, true);
    long second = request(id, "已交付");
    reply(id, second, "已交付", "同意");
    assertThrows(
        Fault.class,
        () -> db.tx.execute(s -> x.proof(101, id, "return-confirmation", row("requestId", rid))));
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(s -> x.proof(101, id, "return-confirmation", row("requestId", second))));
    assertNull(funds.op(id, "refund"));
  }

  @Test
  void listingLifecycle() {
    long id = product().n("itemId");
    long k = db.tx.execute(s -> intents.submit(102, row("itemId", id))).n("intentId");
    Row query =
        row(
            "keyword",
            items.detail(id).s("name"),
            "minPrice",
            "37",
            "maxPrice",
            "39",
            "sort",
            "asc",
            "size",
            1);
    assertTrue(items.search(0, "public", query).n("total") > 0);
    db.tx.execute(s -> items.write(101, id, "withdraw", row("contentVersion", 1)));
    assertThrows(Fault.class, () -> items.detail(id));
    db.tx.execute(s -> items.write(101, id, "publish", row("contentVersion", 1)));
    assertEquals("公开", items.detail(id).s("visibilityStatus"));
    assertEquals(
        "已关闭", db.one("select status from purchase_intent where intentId=?", k).s("status"));
    db.tx.execute(s -> items.write(101, id, "delete", row("contentVersion", 1)));
    assertThrows(Fault.class, () -> items.detail(id));
  }

  @Test
  void repeatedRefundAndStaleFailure() {
    Row t = order(true);
    long id = t.n("tradeId");
    pay(t);
    reply(id, request(id, "未交付"), "未交付", "同意");
    Row refund = funds.op(id, "refund"), result = channel.query(refund.need("operationId"));
    funds.apply(refund, result);
    result.put("result", "FAILED");
    funds.apply(refund, result);
    assertEquals("SUCCESS", funds.op(id, "refund").s("result"));
    assertEquals("已取消", db.order(id).s("status"));
  }

  @Test
  void deliveryCheck() {
    Row t = order(true);
    pay(t);
    long id = t.n("tradeId"), rid = request(id, "未交付");
    reply(id, rid, "已交付", "同意");
    Row q = db.request(id);
    long cid = q.sub("processContext").n("factId");
    assertNull(funds.op(id, "refund"));
    dispute(id, "交付已核实", cid, rid, true);
    x.advance(id);
    assertEquals("待交接", db.order(id).s("status"));
    assertNull(db.order(id).get("inspectionDeadline"));
    assertThrows(Fault.class, () -> request(id, "未交付"));
  }

  @Test
  void receiptRace() throws Exception {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    assertEquals(1, race(() -> h.receipt(102L, id), () -> dispute(id, "受理", cid, 0, true)));
    assertEquals(db.order(id).is("status", "已完成"), funds.op(id, "release") != null);
  }

  @Test
  void releaseAgainstRefund() throws Exception {
    Row t = order(true);
    long id = t.n("tradeId");
    pay(t);
    long rid = request(id, "未交付");
    assertEquals(1, race(() -> reply(id, rid, "未交付", "同意"), () -> h.receipt(102L, id)));
    assertNull(funds.op(id, "release"));
    assertEquals("已取消", db.order(id).s("status"));
  }

  @Test
  void deniedProofAndAccess() {
    Row t = order(false);
    long id = t.n("tradeId");
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s -> h.handover(101, id, row("handoverImages", java.util.List.of("no-file")))));
    assertEquals("待交接", db.order(id).s("status"));
    assertThrows(Fault.class, () -> h.detail(103, id));
  }

  @Test
  void refundAfterCancelled() {
    Row t = order(true);
    long id = t.n("tradeId");
    reply(id, request(id, "未交付"), "未交付", "同意");
    Row original = db.order(id);
    String op =
        db.tx.execute(
            s -> funds.register(original, "collect", row("source", t.n("pendingPaymentId"))));
    Row r = row("operationId", op, "result", "SUCCESS", "amountFen", 3500, "ref", "late" + id);
    funds.apply(funds.op(id, "collect"), r);
    funds.apply(funds.op(id, "collect"), r);
    assertEquals("已取消", db.order(id).s("status"));
    assertNotNull(funds.op(id, "independent"));
  }

  @Test
  void sold() {
    long id = deliver(false);
    Row t = db.order(id);
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s -> intents.submit(103, row("itemId", t.sub("itemSnapshot").n("itemId")))));
    assertThrows(Fault.class, () -> request(id, "未交付"));
  }

  @Autowired org.springframework.context.ApplicationContext app;

  @Test
  void unsentCancel() {
    Row b = order(true);
    long id = b.n("tradeId");
    String key =
        db.tx.execute(
            s -> funds.register(db.order(id), "collect", row("source", b.n("pendingPaymentId"))));
    long rid = request(id, "未交付");
    funds.execute(key);
    assertTrue(channel.query(key) == null || channel.query(key).is("result", "NOT_DEBITED"));
    reply(id, rid, "未交付", "拒绝");
    x.advance(id);
    assertEquals("待付款", db.order(id).s("status"));
  }

  @Test
  void unresolvedThenAbsent() {
    Row b = order(true);
    long id = b.n("tradeId");
    Row p = db.payment(id);
    channel.next.put("collect", "UNKNOWN");
    String key = pay(b).s("operationId");
    reply(id, request(id, "未交付"), "未交付", "拒绝");
    db.update(
        "update demo_channel set result=json_set(result,'$.result','NOT_DEBITED') where"
            + " operationId=?",
        key);
    funds.execute(key);
    x.advance(id);
    assertEquals("待付款", db.order(id).s("status"));
    assertEquals(p.get("expireTime"), db.payment(id).get("expireTime"));
    assertEquals(p.get("paymentLink"), db.payment(id).get("paymentLink"));
    assertEquals("SUCCESS", pay(b).s("result"));
  }

  @Test
  void ownershipBeforeRelease() {
    long id = deliver(true);
    db.update(
        "update sale_listing set saleStatus='在售',activeTradeId=null where activeTradeId=?", id);
    assertThrows(Fault.class, () -> h.receipt(102L, id));
    assertNull(funds.op(id, "release"));
  }

  @Test
  void emptyProof() {
    long id = deliver(true);
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s -> disputes.process(102, id, row("operation", "提交异议", "note", "说明"), false)));
  }

  @Test
  void contradictoryConclusion() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    dispute(id, "协商取消", cid, 0, true);
    long rid = request(id, "已交付");
    reply(id, rid, "已交付", "同意");
    assertThrows(Fault.class, () -> dispute(id, "核实从未交付", cid, rid, true));
    assertNull(funds.op(id, "refund"));
  }

  @Test
  void staleVoid() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上"), a = db.tx.execute(s -> trades.prepare(101, b, true, null));
    channel.generateLink(a);
    db.update(
        "update conversation_message set content=json_set(content,'$.linkAttempts.current.void',1)"
            + " where messageId=?",
        b.n("confirmedMessageId"));
    assertThrows(Fault.class, () -> trades.resume(a));
    assertEquals("VOID", channel.query(a.s("operationId")).s("result"));
  }

  @Test
  void concurrentVoidAndResume() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上"), a = db.tx.execute(s -> trades.prepare(101, b, true, null));
    channel.generateLink(a);
    db.update(
        "update conversation_message set content=json_set(content,'$.linkAttempts.current.void',1)"
            + " where messageId=?",
        b.n("confirmedMessageId"));
    a.put("void", 1);
    assertThrows(Fault.class, () -> trades.resume(a));
    assertThrows(Fault.class, () -> trades.resume(a));
    assertEquals("VOID", channel.query(a.s("operationId")).s("result"));
  }

  @Test
  void linkUnknown() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上");
    channel.next.put("link", "UNKNOWN");
    assertThrows(Fault.class, () -> trades.create(101, b, true));
    Row a = db.tx.execute(s -> trades.prepare(101, b, true, null));
    assertThrows(Fault.class, () -> trades.resume(a));
    db.update(
        "update demo_channel set result=json_set(result,'$.result','SUCCESS') where operationId=?",
        a.s("operationId"));
    Row r = trades.resume(a);
    assertEquals(r.n("tradeId"), trades.resume(a).n("tradeId"));
  }

  @Test
  void staleRenew() {
    Row b = order(true);
    long id = b.n("tradeId"), cid = db.order(id).n("conversationId");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    db.tx.execute(s -> cs.send(102, cid, row("type", "text", "text", "再买", "renew", true)));
    db.update(
        "update conversation_message set sendTime=(select createTime from trade where"
            + " tradeId=?)+interval 1 second where conversationId=? and messageType='text'",
        id,
        cid);
    db.update(
        "update pending_payment set expireTime=(select createTime from trade where"
            + " tradeId=?)+interval 1 hour where tradeId=?",
        id,
        id);
    db.update(
        "update conversation_message set sendTime=(select createTime from trade where"
            + " tradeId=?)+interval 2 second where conversationId=? and messageType='text'",
        id,
        cid);
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s ->
                    cs.send(
                        101,
                        cid,
                        row(
                            "type",
                            "plan",
                            "price",
                            "35",
                            "time",
                            "明天",
                            "location",
                            "校园",
                            "paymentMethod",
                            "线上"))));
  }

  @Test
  void unresolvedBeforeDeadline() {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(t).s("operationId");
    long rid = request(id, "未交付");
    funds.execute(key);
    assertEquals("取消处理中", db.order(id).s("status"));
    assertEquals("待确认", db.request(id).s("confirmationStatus"));
    assertEquals(
        id,
        db.one("select lockedByTradeId from sale_listing where lockedByTradeId=?", id)
            .n("lockedByTradeId"));
    Row r = channel.query(key);
    r.put("result", "SUCCESS");
    funds.apply(funds.op(id, "collect"), r);
    assertEquals("取消处理中", db.order(id).s("status"));
    assertEquals("已支付", db.payment(id).s("paymentStatus"));
    reply(id, rid, "未交付", "拒绝");
    assertEquals("待交接", db.order(id).s("status"));
  }

  @Test
  void acceptedBeforeCallback() {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(t).s("operationId");
    reply(id, request(id, "未交付"), "未交付", "同意");
    assertEquals("取消处理中", db.order(id).s("status"));
    Row r = channel.query(key);
    r.put("result", "SUCCESS");
    funds.apply(funds.op(id, "collect"), r);
    x.advance(id);
    assertEquals("已取消", db.order(id).s("status"));
    assertEquals("SUCCESS", funds.op(id, "refund").s("result"));
  }

  @Test
  void explicitFailureWhileWaiting() {
    Row t = order(true);
    long id = t.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(t).s("operationId");
    long req = request(id, "未交付");
    Row r = channel.query(key);
    r.put("result", "FAILED");
    funds.apply(funds.op(id, "collect"), r);
    assertEquals("已关闭", db.order(id).s("status"));
    assertThrows(Fault.class, () -> reply(id, req, "未交付", "拒绝"));
  }

  @Test
  void payoutReplayed() {
    long id = deliver(true);
    channel.next.put("release", "UNKNOWN");
    h.receipt(102L, id);
    Row a = funds.op(id, "release"), r = channel.query(a.s("operationId"));
    assertThrows(Fault.class, () -> dispute(id, "提交异议", 0, 0, false));
    r.put("result", "SUCCESS");
    funds.apply(a, r);
    funds.apply(a, r);
    r.put("result", "FAILED");
    funds.apply(a, r);
    assertEquals("SUCCESS", funds.op(id, "release").s("result"));
    assertEquals("已完成", db.order(id).s("status"));
  }

  @Test
  void settlementRollback() {
    long id = deliver(true);
    Row t = db.order(id);
    long l = t.n("listingId");
    channel.next.put("release", "UNKNOWN");
    h.receipt(102L, id);
    String op = funds.op(id, "release").s("operationId");
    db.update(
        "update demo_channel set result=json_set(result,'$.result','SUCCESS') where operationId=?",
        op);
    db.update("update sale_listing set saleStatus='在售',activeTradeId=null where listingId=?", l);
    assertThrows(Fault.class, () -> funds.execute(op));
    assertEquals("待确认收货", db.order(id).s("status"));
    db.update("update sale_listing set saleStatus='交易中',activeTradeId=? where listingId=?", id, l);
    funds.execute(op);
    assertEquals("已完成", db.order(id).s("status"));
    assertEquals(op, funds.op(id, "release").s("operationId"));
  }

  @Test
  void ownerAndWindow() {
    long id = deliver(true);
    String r = proofRef(101);
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s ->
                    disputes.process(
                        102,
                        id,
                        row("operation", "提交异议", "note", "问题", "images", java.util.List.of(r)),
                        false)));
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s ->
                    disputes.process(
                        101,
                        id,
                        row("operation", "提交异议", "note", "问题", "images", java.util.List.of(r)),
                        false)));
    long cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    assertThrows(Fault.class, () -> dispute(id, "受理", cid + 1, 0, true));
    assertNull(db.order(id).get("inspectionPausedAt"));
    db.update("update trade set inspectionDeadline=? where tradeId=?", db.now(), id);
    assertThrows(Fault.class, () -> dispute(id, "受理", cid, 0, true));
    h.receipt(null, id);
    assertThrows(Fault.class, () -> dispute(id, "提交异议", 0, 0, false));
  }

  @Test
  void catalogueRights() {
    long i = product().n("itemId");
    assertThrows(
        Fault.class,
        () -> db.tx.execute(s -> items.write(103, i, "withdraw", row("contentVersion", 1))));
    db.tx.execute(
        s -> items.write(101, i, "edit", row("contentVersion", 1, "conditionLevel", "八成新")));
    db.tx.execute(s -> items.write(105, i, "review", row("contentVersion", 2, "approve", false)));
    assertThrows(Fault.class, () -> items.detail(i));
    db.tx.execute(
        s -> items.write(101, i, "edit", row("contentVersion", 2, "description", "教材修订")));
    db.tx.execute(s -> items.write(105, i, "review", row("contentVersion", 3, "approve", true)));
    assertEquals(101, ((Row) items.detail(i).get("seller")).n("id"));
    long id = trades.create(101, plan(i, 102, "线上"), true).n("tradeId");
    for (String op : java.util.List.of("delete", "edit", "withdraw"))
      assertThrows(
          Fault.class, () -> db.tx.execute(s -> items.write(101, i, op, row("contentVersion", 3))));
    assertThrows(Fault.class, () -> items.detail(i));
    assertEquals("待付款", db.order(id).s("status"));
  }

  @Test
  void beforeAndAfterPlan() {
    Row t = order(true);
    long id = t.n("tradeId"), cid = db.order(id).n("conversationId");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    assertThrows(Fault.class, () -> plan(db.order(id).sub("itemSnapshot").n("itemId"), 102, "线上"));
    db.tx.execute(s -> cs.send(102, cid, row("type", "text", "renew", true, "text", "再买")));
    Row b = plan(db.order(id).sub("itemSnapshot").n("itemId"), 102, "线上");
    assertNotEquals(id, trades.create(101, b, true).n("tradeId"));
  }

  @Test
  void replyWithoutPayment() {
    Row t = order(true);
    long id = t.n("tradeId");
    reply(id, request(id, "未交付"), "未交付", "拒绝");
    assertEquals("待付款", db.order(id).s("status"));
    assertEquals(t.time("expireTime"), db.payment(id).time("expireTime"));
  }

  @Test
  void heldLink() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上"), a = db.tx.execute(s -> trades.prepare(101, b, true, null));
    Row link = channel.generateLink(a);
    assertThrows(Fault.class, () -> funds.collect(102, a.n("tradeId"), link.s("ref")));
    assertNull(
        db.find("select tradeId from trade where confirmedMessageId=?", b.n("confirmedMessageId")));
  }

  @Test
  void extraVerified() {
    long id = deliver(true);
    Row a = funds.op(id, "collect"), b = channel.query(a.need("operationId"));
    b.put("ref", "extra-" + id);
    b.put("result", "UNKNOWN");
    funds.apply(a, b);
    assertNull(funds.op(id, "independent"));
    b.put("result", "SUCCESS");
    funds.apply(a, b);
    Row r = funds.op(id, "independent");
    funds.execute(r.s("operationId"));
    Row ok = channel.query(r.need("operationId"));
    funds.apply(r, ok);
    funds.apply(r, ok);
    assertEquals(
        1,
        db.list("select * from payment_operation where action='independent' and tradeId=?", id)
            .size());
    assertEquals("待确认收货", db.order(id).s("status"));
  }

  @Test
  void twoCancelOutcomes() {
    for (String choice : java.util.List.of("同意", "拒绝"))
      for (boolean replyFirst : new boolean[] {true, false}) {
        Row b = order(true);
        long id = b.n("tradeId");
        channel.next.put("collect", "UNKNOWN");
        Row k = pay(b);
        long req = request(id, "未交付");
        Row r = channel.query(k.s("operationId"));
        r.put("result", "SUCCESS");
        if (replyFirst) reply(id, req, "未交付", choice);
        funds.apply(funds.op(id, "collect"), r);
        if (!replyFirst) reply(id, req, "未交付", choice);
        x.advance(id);
        assertEquals(choice.equals("同意") ? "已取消" : "待交接", db.order(id).s("status"));
        assertEquals("已支付", db.payment(id).s("paymentStatus"));
      }
  }

  @Test
  void lockAgainstIndependentRefund() {
    Row a = order(true);
    long id = a.n("tradeId"), item = db.order(id).sub("itemSnapshot").n("itemId");
    channel.next.put("collect", "FAILED");
    pay(a);
    db.tx.execute(
        s ->
            cs.send(
                102,
                db.order(id).n("conversationId"),
                row("type", "text", "renew", true, "text", "重新购买")));
    Row b = trades.create(101, plan(item, 102, "线上"), true);
    Row op = funds.op(id, "collect"), r = channel.query(op.s("operationId"));
    r.put("result", "SUCCESS");
    r.put("ref", "ind" + id);
    funds.apply(op, r);
    funds.execute(funds.op(id, "independent").need("operationId"));
    assertEquals(b.n("tradeId"), db.lock(item).n("lockedByTradeId"));
    assertEquals("待付款", db.payment(b.n("tradeId")).s("paymentStatus"));
  }

  @Test
  void receiptOrAcceptanceFirst() {
    for (boolean first : new boolean[] {true, false}) {
      long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
      if (first) {
        dispute(id, "受理", cid, 0, true);
        assertThrows(Fault.class, () -> h.receipt(102L, id));
        assertNull(funds.op(id, "release"));
      } else {
        channel.next.put("release", "UNKNOWN");
        h.receipt(102L, id);
        assertThrows(Fault.class, () -> dispute(id, "受理", cid, 0, true));
      }
    }
  }

  @Test
  void unknownReturnAndAdmin() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    dispute(id, "协商取消", cid, 0, true);
    long req = request(id, "已交付");
    reply(id, req, "已交付", "同意");
    assertNull(funds.op(id, "refund"));
    assertThrows(
        Fault.class,
        () -> db.tx.execute(s -> x.proof(101, id, "return-confirmation", row("requestId", req))));
    db.tx.execute(
        s ->
            x.proof(
                102,
                id,
                "return-proof",
                row(
                    "requestId",
                    req,
                    "returnTime",
                    "2026-12-26T12:00:00+08:00",
                    "returnImages",
                    java.util.List.of(proofRef(102)))));
    dispute(id, "退货核实", cid, req, false);
    dispute(id, "暂未证实", cid, req, true);
    x.advance(id);
    assertNull(funds.op(id, "refund"));
    dispute(id, "补充证据", cid, req, false);
    dispute(id, "确认退回", cid, req, true);
    channel.next.put("refund", "UNKNOWN");
    x.advance(id);
    assertEquals("取消处理中", db.order(id).s("status"));
    assertEquals(id, db.lock(db.order(id).sub("itemSnapshot").n("itemId")).n("activeTradeId"));
    Row a = funds.op(id, "refund"), r = channel.query(a.need("operationId"));
    r.put("result", "SUCCESS");
    funds.apply(a, r);
    funds.apply(a, r);
    assertEquals("已取消", db.order(id).s("status"));
  }

  @Test
  void concurrentCallback() {
    Row b = order(true);
    long id = b.n("tradeId");
    assertEquals("SUCCESS", pay(b).s("result"));
    Row a = funds.op(id, "collect"), r = channel.query(a.need("operationId"));
    funds.apply(a, r);
    funds.apply(a, r);
    assertEquals(1, db.list("select * from payment_operation where tradeId=?", id).size());
  }

  @Test
  void replayAfterPaid() {
    long id = deliver(true);
    Row r = funds.op(id, "collect"), event = channel.query(r.s("operationId"));
    h.receipt(102L, id);
    for (String type : java.util.List.of("release", "collect")) {
      Row op = funds.op(id, type), result = channel.query(op.need("operationId"));
      funds.apply(op, result);
      result.put("result", "FAILED");
      funds.apply(op, result);
      assertEquals("SUCCESS", funds.op(id, type).s("result"));
    }
    assertEquals("已完成", db.order(id).s("status"));
    assertNull(funds.op(id, "independent"));
  }

  @Test
  void retryUnpaid() {
    Row b = order(true);
    long id = b.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(b).need("operationId");
    reply(id, request(id, "未交付"), "未交付", "拒绝");
    assertThrows(Fault.class, () -> pay(b));
    assertThrows(Fault.class, () -> request(id, "未交付"));
    db.update(
        "update demo_channel set result=json_set(result,'$.result','NOT_DEBITED') where"
            + " operationId=?",
        key);
    funds.execute(key);
    x.advance(id);
    assertEquals("待付款", db.order(id).s("status"));
    assertEquals("SUCCESS", pay(b).s("result"));
  }

  @Test
  void orderFiltersAndQueue() {
    long i = product().n("itemId"), b = product().n("itemId");
    db.tx.execute(
        s -> items.write(101, b, "edit", row("contentVersion", 1, "originalPrice", "19.80")));
    db.tx.execute(s -> items.write(105, b, "review", row("contentVersion", 2, "approve", true)));
    for (String sort : java.util.List.of("asc", "desc")) {
      Row q =
          row(
              "category",
              "学习资料",
              "keyword",
              "教材",
              "minPrice",
              "19.80",
              "maxPrice",
              "38",
              "sort",
              sort,
              "size",
              1,
              "page",
              1);
      Row r = items.search(0, "public", q);
      assertTrue(r.n("total") >= 2);
      var one = (java.util.List<?>) r.get("items");
      assertEquals(1, one.size());
      q.put("page", 2);
      assertNotEquals(one, items.search(0, "public", q).get("items"));
    }
    long head = db.tx.execute(s -> intents.submit(102, row("itemId", i))).n("intentId");
    long next = db.tx.execute(s -> intents.submit(103, row("itemId", i))).n("intentId");
    db.tx.execute(s -> intents.handle(101, head, "accept", new Row()));
    assertThrows(
        Fault.class, () -> db.tx.execute(s -> intents.handle(101, next, "accept", new Row())));
    db.tx.execute(s -> intents.handle(102, head, "withdraw", new Row()));
    db.tx.execute(s -> intents.handle(101, next, "accept", new Row()));
    assertEquals(
        "协商中", db.one("select status from purchase_intent where intentId=?", next).s("status"));
  }

  @Test
  void failedLinkThenReissue() {
    Row b = plan(product().n("itemId"), 102, "线上");
    channel.next.put("link", "FAILED");
    assertThrows(Fault.class, () -> trades.create(101, b, true));
    assertNull(
        db.find("select tradeId from trade where confirmedMessageId=?", b.n("confirmedMessageId")));
    Row created = trades.create(101, b, true);
    assertEquals(created.n("tradeId"), trades.create(101, b, true).n("tradeId"));
  }

  @Test
  void screenshotNotReusable() {
    long a = deliver(true), b = deliver(true);
    String ref = proofRef(102);
    Row body = row("operation", "提交异议", "note", "缺件", "images", java.util.List.of(ref));
    db.tx.execute(s -> disputes.process(102, a, body, false));
    assertThrows(Fault.class, () -> db.tx.execute(s -> disputes.process(102, b, body, false)));
  }

  @Test
  void expiryWithUnresolved() {
    Row b = order(true);
    long id = b.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String k = pay(b).need("operationId");
    request(id, "未交付");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    funds.execute(k);
    assertEquals("取消处理中", db.order(id).s("status"));
    db.update(
        "update demo_channel set result=json_set(result,'$.result','NOT_DEBITED') where"
            + " operationId=?",
        k);
    funds.execute(k);
    assertEquals("已关闭", db.order(id).s("status"));
    assertEquals("已超时", db.payment(id).s("paymentStatus"));
  }

  @Test
  void disputedDuringAutomatic() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    assertThrows(Fault.class, () -> h.receipt(null, id));
    assertEquals("异议处理中", db.order(id).s("status"));
    assertNull(funds.op(id, "release"));
  }

  @Test
  void duplicateSellerAndBuyer() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    assertThrows(
        Fault.class,
        () ->
            db.tx.execute(
                s ->
                    disputes.process(
                        103,
                        id,
                        row(
                            "operation",
                            "补充证据",
                            "complaintId",
                            cid,
                            "images",
                            java.util.List.of(proofRef(103))),
                        false)));
    db.tx.execute(
        s ->
            disputes.process(
                101,
                id,
                row(
                    "operation",
                    "补充证据",
                    "complaintId",
                    cid,
                    "images",
                    java.util.List.of(proofRef(101)),
                    "note",
                    "卖家凭据"),
                false));
    assertEquals("待确认收货", db.order(id).s("status"));
  }

  @Test
  void closedDebitAtExpiry() {
    Row b = order(true);
    long id = b.n("tradeId");
    String key =
        db.tx.execute(
            s -> funds.register(db.order(id), "collect", row("source", b.n("pendingPaymentId"))));
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.execute(key);
    assertEquals("已关闭", db.order(id).s("status"));
    Row r = channel.query(key);
    r.put("ref", "actual" + key);
    r.put("result", "SUCCESS");
    Row op = db.one("select * from payment_operation where operationId=?", key);
    funds.apply(op, r);
    funds.apply(op, r);
    assertEquals("已超时", db.payment(id).s("paymentStatus"));
    assertEquals(
        1,
        db.list("select * from payment_operation where tradeId=? and action='independent'", id)
            .size());
  }

  @Test
  void reverseCloseOrdering() {
    Row b = order(true);
    long id = b.n("tradeId");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(b).need("operationId");
    Row op = funds.op(id, "collect"), r = channel.query(key);
    r.put("result", "SUCCESS");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    assertEquals("待付款", db.order(id).s("status"));
    funds.apply(op, r);
    funds.expire(id);
    assertEquals("待交接", db.order(id).s("status"));
  }

  @Test
  void refundAfterNewLink() {
    Row b = order(true);
    long id = b.n("tradeId"), i = db.order(id).sub("itemSnapshot").n("itemId");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    db.tx.execute(
        s ->
            cs.send(
                102,
                db.order(id).n("conversationId"),
                row("type", "text", "text", "再买", "renew", true)));
    Row next = trades.create(101, plan(i, 102, "线上"), true);
    String key =
        db.tx.execute(
            s -> funds.register(db.order(id), "collect", row("source", b.n("pendingPaymentId"))));
    Row r =
        row(
            "operationId",
            key,
            "amountFen",
            3500,
            "result",
            "SUCCESS",
            "ref",
            "late" + id,
            "created",
            db.now().toString());
    funds.apply(funds.op(id, "collect"), r);
    funds.execute(funds.op(id, "independent").need("operationId"));
    assertEquals(next.n("tradeId"), db.lock(i).n("lockedByTradeId"));
    assertEquals("已关闭", db.order(id).s("status"));
  }

  @Test
  void lateBankAfterTerminal() {
    for (String mode : java.util.List.of("FAILED", "TIMEOUT")) {
      Row b = order(true);
      long id = b.n("tradeId");
      String key =
          db.tx.execute(
              s -> funds.register(db.order(id), "collect", row("source", b.n("pendingPaymentId"))));
      if (mode.equals("FAILED")) {
        channel.next.put("collect", "FAILED");
        funds.execute(key);
      } else {
        db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
        funds.execute(key);
      }
      Row op = db.one("select * from payment_operation where operationId=?", key);
      Row r = channel.query(key);
      r.put("result", "SUCCESS");
      r.put("ref", "late" + key);
      funds.apply(op, r);
      funds.apply(op, r);
      String independent = funds.op(id, "independent").s("operationId");
      funds.execute(independent);
      assertEquals("已关闭", db.order(id).s("status"));
      assertEquals("SUCCESS", funds.op(id, "independent").s("result"));
      assertEquals(
          1,
          db.list("select * from payment_operation where tradeId=? and action='independent'", id)
              .size());
    }
  }

  @Test
  void refundDeniedOnProofOnly() {
    long id = deliver(true), cid = dispute(id, "提交异议", 0, 0, false).n("complaintId");
    dispute(id, "受理", cid, 0, true);
    dispute(id, "协商取消", cid, 0, true);
    long r = request(id, "已交付");
    reply(id, r, "已交付", "同意");
    db.tx.execute(
        s ->
            x.proof(
                102,
                id,
                "return-proof",
                row(
                    "requestId",
                    r,
                    "returnTime",
                    "2026-12-24T10:00:00+08:00",
                    "returnImages",
                    java.util.List.of(proofRef(102)))));
    assertNull(funds.op(id, "refund"));
    assertThrows(Fault.class, () -> dispute(id, "核实从未交付", cid, r, true));
    assertThrows(Fault.class, () -> dispute(id, "确认退回", cid, r, true));
    assertEquals("取消处理中", db.order(id).s("status"));
  }

  @Test
  void closedWithActivePayment() {
    Row t = order(true);
    long id = t.n("tradeId");
    String key =
        db.tx.execute(
            s -> funds.register(db.order(id), "collect", row("source", t.n("pendingPaymentId"))));
    request(id, "未交付");
    assertThrows(Fault.class, () -> pay(t));
    funds.execute(key);
    funds.execute(key);
    assertEquals("NOT_DEBITED", channel.query(key).s("result"));
    assertEquals("待确认", db.request(id).s("confirmationStatus"));
    assertEquals("取消处理中", db.order(id).s("status"));
    assertEquals(
        id,
        db.one("select lockedByTradeId from sale_listing where lockedByTradeId=?", id)
            .n("lockedByTradeId"));
  }

  @Test
  void repeatedApplyAfterTimeout() {
    Row t = order(true);
    long id = t.n("tradeId");
    long req = request(id, "未交付");
    db.update("update pending_payment set expireTime=? where tradeId=?", db.now(), id);
    funds.expire(id);
    assertThrows(Fault.class, () -> reply(id, req, "未交付", "拒绝"));
    funds.expire(id);
    assertEquals("已关闭", db.order(id).s("status"));
    assertEquals("已终止", db.request(id).s("executionStatus"));
  }

  @Test
  void switchedIntentAndProof() {
    long item = product().n("itemId");
    long intent = db.tx.execute(s -> intents.submit(102, row("itemId", item))).n("intentId");
    db.tx.execute(s -> intents.handle(101, intent, "accept", new Row()));
    Row b = plan(item, 102, "线上");
    db.tx.execute(s -> intents.handle(102, intent, "withdraw", new Row()));
    assertThrows(Fault.class, () -> trades.create(101, b, true));
  }

  @Test
  void paymentReplayOnStoredOperation() throws Exception {
    Row b = order(true);
    long id = b.n("tradeId");
    assertEquals(2, race(() -> pay(b), () -> pay(b)));
    Row a = funds.op(id, "collect");
    funds.apply(a, channel.query(a.s("operationId")));
    assertEquals("已支付", db.payment(id).s("paymentStatus"));
    assertEquals(
        1,
        db.list("select * from payment_operation where tradeId=? and action='collect'", id).size());
  }

  @Test
  void receiptReleaseGuards() {
    for (boolean refundFirst : new boolean[] {true, false}) {
      long id = deliver(true);
      if (refundFirst) {
        db.tx.execute(
            s ->
                funds.register(
                    db.order(id),
                    "refund",
                    row("source", funds.op(id, "collect").s("providerRef"), "requestId", id())));
        assertThrows(Fault.class, () -> h.receipt(102L, id));
        assertNull(funds.op(id, "release"));
      } else {
        channel.next.put("release", "UNKNOWN");
        h.receipt(102L, id);
        assertThrows(Fault.class, () -> request(id, "已交付"));
        assertNull(funds.op(id, "refund"));
      }
    }
  }

  @Test
  void haltBeforeDebitAfterRejection() {
    Row b = order(true);
    long id = b.n("tradeId");
    long listing = db.order(id).n("listingId");
    var cutoff = db.payment(id).time("expireTime");
    channel.next.put("collect", "UNKNOWN");
    String key = pay(b).s("operationId");
    long req = request(id, "未交付");
    reply(id, req, "未交付", "拒绝");
    assertThrows(Fault.class, () -> pay(b));
    assertThrows(Fault.class, () -> request(id, "未交付"));
    assertEquals(id, db.lock(db.order(id).sub("itemSnapshot").n("itemId")).n("lockedByTradeId"));
    db.update(
        "update demo_channel set result=json_set(result,'$.result','NOT_DEBITED') where"
            + " operationId=?",
        key);
    funds.execute(key);
    x.advance(id);
    assertEquals("待付款", db.order(id).s("status"));
    assertEquals(cutoff, db.payment(id).time("expireTime"));
    assertEquals("已拒绝", db.request(id).s("confirmationStatus"));
    assertEquals(1, db.list("select * from trade_cancellation where tradeId=?", id).size());
    assertEquals(b.s("paymentLink"), db.payment(id).s("paymentLink"));
    assertEquals(listing, db.order(id).n("listingId"));
  }

  @Test
  void sameMessageLostResult() {
    long i = product().n("itemId");
    Row b = plan(i, 102, "线上");
    Row entry = db.tx.execute(s -> trades.prepare(101, b, true, null));
    Row link = channel.generateLink(entry);
    db.tx.execute(s -> trades.prepare(101, b, true, link));
    Row again = trades.resume(entry);
    long tid = entry.n("tradeId");
    assertEquals(tid, again.n("tradeId"));
    assertEquals(
        1,
        db.list("select * from trade where confirmedMessageId=?", b.n("confirmedMessageId"))
            .size());
    assertEquals(1, db.list("select * from pending_payment where tradeId=?", tid).size());
    assertEquals(tid, db.lock(i).n("lockedByTradeId"));
    assertEquals("SUCCESS", channel.query(entry.s("operationId")).s("result"));
  }

  @Test
  void handoverNoProofNeverStartsClock() {
    long id = order(false).n("tradeId");
    Row evidence = proof();
    assertThrows(Fault.class, () -> request(id, "已交付"));
    db.tx.execute(s -> h.handover(101, id, evidence));
    assertThrows(Fault.class, () -> request(id, "未交付"));
    assertNull(db.order(id).get("inspectionDeadline"));
    assertNull(funds.op(id, "release"));
  }

  @Test
  void phase9HandoverRetry() {
    Row t = order(true);
    pay(t);
    long tid = t.n("tradeId");
    Row body = proof();
    body.put("actualHandoverTime", "2026-12-29T16:31:00Z");
    String key = "lost-" + tid;
    for (String attempt : java.util.List.of(key, key, "again-" + tid)) {
      db.write(101, attempt, "handover"+tid, body, () -> h.handover(101, tid, body));
      Row saved = db.order(tid);
      assertEquals(java.time.LocalDateTime.parse("2026-12-30T00:31"), saved.time("actualHandoverTime"));
      assertEquals(saved.time("firstHandoverSubmitTime").plusHours(72),saved.time("inspectionDeadline"));

    }
    assertEquals(1,db.list("select * from demo_event where ref=? and event='交接凭证'",tid).size());
  }

  @Test
  void phase9InvalidProof() {
    long tid=order(false).n("tradeId");
    for(String field: java.util.List.of("actualHandoverTime","actualHandoverLocation","handoverImages")) {
      Row b=proof();
      b.put(field,field.equals("actualHandoverTime")?"23:00":"");
      Fault fault=assertThrows(Fault.class,()->db.tx.execute(st->h.handover(101,tid,b)));
      assertTrue(fault.getMessage().contains("交接"));
      assertEquals("待交接",db.order(tid).s("status"));
    }
  }

  @Test
  void phase9NoPaymentWhileCancelling() {
    Row t=order(true);
    long tid=t.n("tradeId");
    request(tid,"未交付");
    assertThrows(Fault.class,()->pay(t));
    assertNull(funds.op(tid,"collect"));
    assertEquals("待付款",db.payment(tid).s("paymentStatus"));
  }

  @Test
  void phase9PrivateViews() throws Exception {
    long tid=deliver(true);
    long cid=db.order(tid).n("conversationId");
    String token=demo.login(103).s("token");
    for(String path:java.util.List.of("/demo/trades/"+tid+"/cases","/admin/trade-cases","/conversations/"+cid+"/messages")) {
      assertEquals(403,mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
          .get("/api/v1"+path).header("Authorization",token)).andReturn().getResponse().getStatus());
    }
  }
}
