package campus.gift;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(
  properties = "spring.datasource.url=jdbc:h2:mem:gift;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
)
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GiftTest {

  @Autowired
  GiftDb db;

  @Autowired
  MockMvc mvc;

  @Autowired
  ObjectMapper json;

  @Test
  void sessionFixtures() {
    assertEquals(5, db.count("select count(*) from gift_session"));
  }

  JsonNode call(int actor, MockHttpServletRequestBuilder req, Object body, int expected, String key)
    throws Exception {
    if (actor != 0) req.header("Authorization", "Bearer local-" + actor);
    if (key != null) req.header("Idempotency-Key", key);
    if (body != null) req.contentType("application/json").content(json.writeValueAsBytes(body));
    var res = mvc.perform(req).andReturn().getResponse();
    assertEquals(
      expected,
      res.getStatus(),
      new String(res.getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8)
    );
    return json.readTree(res.getContentAsByteArray()).path("data");
  }

  JsonNode send(int actor, String url, Object body, int expected) throws Exception {
    return call(actor, post("/api/v1" + url), body, expected, UUID.randomUUID().toString());
  }

  Map<String, Object> form(int actor) {
    var ref = UUID.randomUUID().toString();
    db.sql.update("insert into gift_file values(?,?,?,?)", ref, actor, "gift", new byte[] { 1 });
    return new HashMap<>(
      Map.of(
        "name",
        "英文书",
        "description",
        "少量批注",
        "category",
        "学习资料",
        "conditionLevel",
        "八成新",
        "images",
        List.of(ref)
      )
    );
  }

  long publish() throws Exception {
    long id = send(1, "/gifts", form(1), 200).get("listingId").asLong();
    send(5, "/gift-reviews/" + id, Map.of("contentVersion", 1, "decision", "通过"), 200);
    return id;
  }

  @Test
  void versionedReview() throws Exception {
    var form = form(1);
    send(0, "/gifts", form, 401);
    send(2, "/gifts", form, 403);
    long id = send(1, "/gifts", form, 200).get("listingId").asLong();
    var review = "/gift-reviews/" + id;
    call(0, get("/api/v1/gifts/" + id), null, 404, null);
    send(5, review, Map.of("contentVersion", 1, "decision", "驳回", "reason", "图片不清"), 200);
    form.put("contentVersion", 1);
    call(1, put("/api/v1/gifts/" + id), form, 200, "edit");
    send(5, review, Map.of("contentVersion", 1, "decision", "通过"), 409);
    send(5, review, Map.of("contentVersion", 2, "decision", "通过"), 200);
    assertTrue(call(0, get("/api/v1/gifts?keyword=英文书"), null, 200, null).get("total").asInt() > 0);
  }

  long apply(int actor, long id) throws Exception {
    return send(actor, "/claims", Map.of("listingId", id), 200).get("applicationId").asLong();
  }

  @Test
  void withdrawalAndReplay() throws Exception {
    long id = publish();
    var data = Map.of("listingId", id);
    send(1, "/claims", data, 403);
    var first = call(2, post("/api/v1/claims"), data, 200, "same");
    assertEquals(first, call(2, post("/api/v1/claims"), data, 200, "same"));
    call(2, post("/api/v1/claims"), Map.of("listingId", id, "reason", "新说明"), 409, "same");
    String url = "/claims/" + first.get("applicationId") + "/withdraw";
    call(3, get("/api/v1/gifts/" + id + "/claims"), null, 403, null);
    send(3, url, null, 403);
    send(2, url, null, 200);
    send(2, "/claims", data, 409);
    send(3, "/claims", Map.of("listingId", id, "reason", "长".repeat(151)), 400);
  }

  long allocate(long id) throws Exception {
    return send(1, "/gifts/" + id + "/allocation", Map.of(), 200).get("handoverId").asLong();
  }

  @Test
  void concurrentAllocation() throws Exception {
    long id = publish(), first = apply(2, id), second = apply(3, id);
    db.sql.update("update claim_application set submit_time=current_timestamp(3) where listing_id=?", id);
    send(1, "/gifts/" + id + "/allocation", Map.of("applicationId", second), 400);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var a = pool.submit(() -> allocate(id));
      var b = pool.submit(() -> allocate(id));
      assertEquals(a.get(), b.get());
      assertEquals(
        first,
        db.one("select application_id from gift_handover where handover_id=?", a.get()).get("applicationId")
      );
    } finally {
      pool.shutdownNow();
    }
    send(3, "/claims/" + second + "/withdraw", null, 200);
    send(2, "/claims/" + first + "/withdraw", null, 409);
    allocate(id);
  }

  @Test
  void appointmentsAndFinish() throws Exception {
    long id = publish();
    apply(2, id);
    String h = "/handovers/" + allocate(id);
    call(3, get("/api/v1" + h), null, 403, null);
    var plan = new HashMap<String, Object>(
      Map.of("meetingTime", "2098-01-01T12:00:00+08:00", "meetingPlace", "图书馆", "planVersion", 0)
    );
    assertEquals(
      "2098-01-01T12:00+08:00",
      java.time.OffsetDateTime.parse(send(2, h + "/plans", plan, 200).get("meetingTime").asText()).toString()
    );
    send(2, h + "/confirm", Map.of("planVersion", 1), 403);
    plan.put("planVersion", 1);
    assertEquals(
      "2098-01-01T12:00+08:00",
      java.time.OffsetDateTime.parse(send(2, h + "/plans", plan, 200).get("meetingTime").asText()).toString()
    );
    var conflict = send(1, h + "/confirm", Map.of("planVersion", 1), 409);
    assertEquals(2, conflict.path("planVersion").asInt());
    assertEquals("待确认", conflict.path("appointmentStatus").asText());
    assertEquals("待交接", send(1, h + "/confirm", Map.of("planVersion", 2), 200).get("status").asText());
    send(2, h + "/complete", null, 403);
    var done = send(1, h + "/complete", null, 200);
    assertEquals("已确认", done.path("appointmentStatus").asText());
    assertTrue(done.path("appointmentEndReason").isNull());
    assertEquals(done.get("finishTime"), send(1, h + "/complete", null, 200).get("finishTime"));
    send(2, h + "/cancel", null, 409);
  }

  @Test
  void cancellationAndClosure() throws Exception {
    long id = publish();
    apply(2, id);
    apply(3, id);
    long last = apply(4, id);
    long first = allocate(id);
    String queue = "/api/v1/gifts/" + id + "/claims";
    assertEquals("待交接", call(1, get(queue), null, 200, null).at("/items/0/giftStatus").asText());
    send(2, "/handovers/" + first + "/cancel", null, 200);
    assertEquals("开放申请", call(1, get(queue), null, 200, null).at("/items/0/giftStatus").asText());
    long second = allocate(id);
    assertNotEquals(first, second);
    send(1, "/handovers/" + first + "/complete", null, 409);
    send(5, "/gift-reviews/" + id, Map.of("contentVersion", 1, "decision", "停止展示", "reason", "违规"), 200);
    assertEquals("已关闭", send(1, "/handovers/" + second + "/cancel", null, 200).get("giftStatus").asText());
    assertEquals(
      "未获选",
      db.one("select status from claim_application where application_id=?", last).get("status")
    );
  }

  @Test
  void privateConversationAndReport() throws Exception {
    long id = publish();
    apply(2, id);
    long h = allocate(id);
    var details = call(2, get("/api/v1/handovers/" + h), null, 200, null);
    var chat = Map.of("itemId", details.get("itemId"), "conversationType", "赠送", "handoverId", h);
    send(3, "/conversations", chat, 403);
    var conversation = send(1, "/conversations", chat, 200);
    assertEquals(conversation, send(2, "/conversations", chat, 200));
    var url = "/conversations/" + conversation.get("conversationId") + "/messages";
    send(2, url, Map.of("body", "明天见"), 200);
    call(4, get("/api/v1" + url), null, 403, null);
    send(2, "/handovers/" + h + "/cancel", null, 200);
    send(2, url, Map.of("body", "已结束"), 409);
    call(2, get("/api/v1" + url), null, 200, null);
    var report = Map.of("targetId", h, "targetType", "赠送交接", "reason", "爽约", "description", "未到场");
    send(3, "/complaints", report, 403);
    send(2, "/complaints", report, 200);
    call(2, get("/api/v1/gift-notices"), null, 200, null);
  }

  @Test
  void concurrentCompletionAndCancellation() throws Exception {
    long listing = publish();
    long winner = apply(2, listing), other = apply(3, listing);
    long handover = allocate(listing);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var calls = List.<java.util.concurrent.Callable<Integer>>of(
        () -> transition(1, handover, "complete"),
        () -> transition(2, handover, "cancel")
      );
      var results = pool.invokeAll(calls);
      assertEquals(Set.of(200, 409), Set.of(results.get(0).get(), results.get(1).get()));
      var done = db.one("select status from gift_handover where handover_id=?", handover).get("status");
      assertEquals(
        done,
        db.one("select status from claim_application where application_id=?", winner).get("status")
      );
      boolean delivered = "已完成".equals(done);
      assertEquals(
        delivered ? "已完成" : "开放申请",
        db.one("select gift_status from gift_listing where listing_id=?", listing).get("giftStatus")
      );
      assertEquals(
        delivered ? "未获选" : "待处理",
        db.one("select status from claim_application where application_id=?", other).get("status")
      );
    } finally {
      pool.shutdownNow();
    }
  }

  private int transition(int user, long id, String action) throws Exception {
    return mvc
      .perform(
        post("/api/v1/handovers/" + id + "/" + action)
          .header("Authorization", "Bearer local-" + user)
          .header("Idempotency-Key", UUID.randomUUID().toString())
      )
      .andReturn()
      .getResponse()
      .getStatus();
  }

  @Test
  void restrictionClosesQueueAndRejectsNewClaims() throws Exception {
    long listing = publish();
    long claim = apply(2, listing);
    send(
      5,
      "/gift-reviews/" + listing,
      Map.of("contentVersion", 1, "decision", "停止展示", "reason", "内容违规"),
      200
    );
    send(4, "/claims", Map.of("listingId", listing), 409);
    call(0, get("/api/v1/gifts/" + listing), null, 404, null);
    assertEquals(
      "未获选",
      db.one("select status from claim_application where application_id=?", claim).get("status")
    );
    assertEquals(
      "已关闭",
      db.one("select gift_status from gift_listing where listing_id=?", listing).get("giftStatus")
    );
  }

  @Test
  void deliveryEndsOnlyUnconfirmedPlans() throws Exception {
    long id = publish();
    apply(2, id);
    String h = "/handovers/" + allocate(id);
    var plan = Map.of("planVersion", 0, "meetingPlace", "图书馆",
      "meetingTime", java.time.OffsetDateTime.now().plusDays(1).toString());
    send(2, h + "/plans", plan, 200);
    var done = send(1, h + "/complete", null, 200);
    assertEquals("已取消", done.path("appointmentStatus").asText());
    assertEquals("已交付", done.path("appointmentEndReason").asText());
    assertTrue(done.path("cancelReason").isNull());
    send(1, h + "/confirm", Map.of("planVersion", 1), 409);
    assertEquals(done, send(1, h + "/complete", null, 200));

    long direct = publish();
    apply(2, direct);
    var directResult = send(1, "/handovers/" + allocate(direct) + "/complete", null, 200);
    assertEquals("未预约", directResult.path("appointmentStatus").asText());
    assertTrue(directResult.path("appointmentEndReason").isNull());
  }


  @Test
  void reviewRetriesRespectPermissionsVersionAndOriginalDecision() throws Exception {
    var data = form(1);
    long id = send(1, "/gifts", data, 200).path("listingId").asLong();
    String url = "/gift-reviews/" + id;
    var decision = Map.of("contentVersion", 1, "decision", "通过");
    var original = call(5, post("/api/v1" + url), decision, 200, "review");
    assertEquals(original, send(5, url, decision, 200));
    send(5, url, Map.of("contentVersion", 1, "decision", "通过", "reason", "补写理由"), 409);
    send(5, url, Map.of("contentVersion", 1, "decision", "驳回", "reason", "改判"), 409);
    assertEquals(1, db.count("select count(*) from gift_notice where listing_id=?", id));
    db.sql.update("update gift_account set moderator=false where id=5");
    try {
      call(5, post("/api/v1" + url), decision, 403, "review");
    } finally {
      db.sql.update("update gift_account set moderator=true where id=5");
    }
    data.put("contentVersion", 1);
    data.put("name", "修改后");
    call(1, put("/api/v1/gifts/" + id), data, 200, "revise");
    call(5, post("/api/v1" + url), decision, 409, "review");
    var snapshot = db.one("select content_snapshot from gift_review_task t join gift_listing g " +
      "on g.item_id=t.item_id where g.listing_id=? and t.content_version=1", id);
    assertEquals("英文书", json.readTree(snapshot.get("contentSnapshot").toString()).get("name").asText());
    String revised = db.sql.queryForObject("select content_snapshot from gift_review_task t join gift_listing g " +
      "on g.item_id=t.item_id where g.listing_id=? and t.content_version=2", String.class, id);
    assertEquals(2, json.readTree(revised).path("contentVersion").asInt());
  }

  @Test
  void publishedReviewListAndRestrictionRetainAuditAndActiveHandover() throws Exception {
    long id = publish();
    apply(2, id);
    long waiting = apply(3, id);
    long h = allocate(id);
    String url = "/gift-reviews/" + id;
    call(2, get("/api/v1/gift-reviews?visibilityStatus=已公开"), null, 403, null);
    var cards = call(5, get("/api/v1/gift-reviews?visibilityStatus=已公开&size=50"), null, 200, null);
    assertTrue(cards.get("items").findValues("listingId").stream().anyMatch(n -> n.asLong() == id));
    send(5, url, Map.of("contentVersion", 1, "decision", "停止展示", "reason", " "), 400);
    send(5, url, Map.of("contentVersion", 1, "decision", "停止展示", "reason", "核实违规"), 200);
    assertEquals("待交接", call(2, get("/api/v1/handovers/" + h), null, 200, null).get("status").asText());
    assertEquals("待处理", db.one("select status from claim_application where application_id=?", waiting).get("status"));
    assertEquals("核实违规", db.one("select r.reason from gift_restriction r join gift_listing g " +
      "on g.item_id=r.item_id where g.listing_id=?", id).get("reason"));
    assertEquals("已关闭", send(2, "/handovers/" + h + "/cancel", null, 200).get("giftStatus").asText());
    assertEquals("未获选", db.one("select status from claim_application where application_id=?", waiting).get("status"));
  }


  @Test
  void allocationReplayDoesNotDependOnRemainingApplicants() throws Exception {
    long id = publish();
    apply(2, id);
    long waiting = apply(3, id);
    String url = "/api/v1/gifts/" + id + "/allocation";
    var first = call(1, post(url), Map.of(), 200, "assign");
    var identity = org.mockito.Mockito.mock(CampusIdentity.class);
    org.mockito.Mockito.when(identity.current("Bearer local-1"))
      .thenReturn(new CampusIdentity.Member(1, "林晓", true, false, true, List.of()));
    org.mockito.Mockito.when(identity.member(3)).thenThrow(new Api.Failure(503, "用户服务暂时不可用"));
    db.campus = identity;
    try {
      // Neither replay nor a new request for the active handover needs a second allocation.
      assertEquals(first, call(1, post(url), Map.of(), 200, "assign"));
      assertEquals(first, call(1, post(url), Map.of(), 200, "again"));
      send(1, "/handovers/" + first.get("handoverId") + "/cancel", null, 200);
      assertEquals(first, call(1, post(url), Map.of(), 200, "assign"));
      call(1, post(url), Map.of(), 503, "redistribute");
      assertEquals("待处理", db.one("select status from claim_application where application_id=?", waiting).get("status"));
    } finally {
      db.campus = null;
    }
    assertNotEquals(first.get("handoverId").asLong(), allocate(id));
  }

  @Test
  void withdrawnHistoryPreventsEditsAndSecondApplication() throws Exception {
    long id = publish();
    long claim = apply(2, id);
    send(2, "/claims/" + claim + "/withdraw", null, 200);
    var data = form(1);
    data.put("contentVersion", 1);
    call(1, put("/api/v1/gifts/" + id), data, 409, "edit");
    var gift = call(2, get("/api/v1/gifts/" + id), null, 200, null);
    assertFalse(gift.get("canApply").asBoolean());
    send(2, "/claims", Map.of("listingId", id), 409);
  }


  @Test
  void uploadsLimitOriginalSizeAndBindEvidenceToItsHandover() throws Exception {
    byte[] photo;
    try (var input = getClass().getResourceAsStream("/demo/books.jpg")) {
      photo = input.readAllBytes();
    }
    var oversized = Arrays.copyOf(photo, 2 * 1024 * 1024 + 1);
    call(1, multipart("/api/v1/files").file("file", oversized), null, 400, "oversized");
    long first = publish(), second = publish();
    apply(2, first);
    apply(2, second);
    long target = allocate(first), unrelated = allocate(second);
    call(3, multipart("/api/v1/files").file("file", photo)
      .param("purpose", "evidence").param("targetId", String.valueOf(target)), null, 403, "outsider");

    var proof = call(2, multipart("/api/v1/files").file("file", photo)
      .param("purpose", "evidence").param("targetId", String.valueOf(target)), null, 200, "photo");
    assertEquals("image/png", proof.path("type").asText());
    assertTrue(proof.path("size").asLong() > 0);
    String ref = proof.get("ref").asText();
    String path = "/api/v1/files/" + ref;
    assertEquals(path, proof.get("previewUrl").asText());
    call(1, get(path), null, 403, null);
    var view = mvc.perform(get(path).header("Authorization", "Bearer local-2")).andReturn().getResponse();
    assertEquals(200, view.getStatus());
    assertEquals(proof.path("size").asInt(), view.getContentAsByteArray().length);
    var report = new HashMap<String, Object>(Map.of(
      "targetType", "赠送交接", "targetId", unrelated, "evidence", List.of(ref),
      "reason", "物品损坏", "description", "外壳破裂"));
    send(2, "/complaints", report, 403);
    report.put("targetId", target);
    send(2, "/complaints", report, 200);
  }

  @Test
  void campusModerationDoesNotGrantStudentEligibility() throws Exception {
    long id = publish();
    var identity = org.mockito.Mockito.mock(CampusIdentity.class);
    org.mockito.Mockito.when(identity.current("Bearer local-5"))
      .thenReturn(new CampusIdentity.Member(5, "审核员", false, true, false, List.of()));
    db.campus = identity;
    try {
      var profile = call(5, get("/api/v1/gift-profile"), null, 200, null);
      assertTrue(profile.get("moderator").asBoolean());
      assertFalse(profile.get("eligible").asBoolean());
      assertFalse(call(5, get("/api/v1/gifts/" + id), null, 200, null).get("canApply").asBoolean());
      send(5, "/claims", Map.of("listingId", id), 403);
      send(5, "/gift-reviews/" + id,
        Map.of("decision", "停止展示", "contentVersion", 1, "reason", "违反规定"), 200);
    } finally {
      db.campus = null;
      db.sql.update("update gift_account set eligible=false where id=5");
    }
  }

  @Test
  void failedHandoverInsertRollsBackSelectionAndNotices() throws Exception {
    long id = publish();
    long claim = apply(2, id);
    String url = "/gifts/" + id + "/allocation";
    int before = db.count("select count(*) from gift_notice where listing_id=?", id);
    db.sql.execute("alter table gift_handover add constraint fail_insert check (application_id <> " + claim + ")");
    try {
      var failure = assertThrows(jakarta.servlet.ServletException.class, () ->
        mvc.perform(post("/api/v1" + url).header("Authorization", "Bearer local-1")
          .header("Idempotency-Key", "failed-handover")));
      assertInstanceOf(org.springframework.dao.DataIntegrityViolationException.class, failure.getCause());
    } finally {
      db.sql.execute("alter table gift_handover drop constraint fail_insert");
    }
    assertEquals("待处理", db.one("select status from claim_application where application_id=?", claim).get("status"));
    assertEquals("开放申请", db.one("select gift_status from gift_listing where listing_id=?", id).get("giftStatus"));
    assertEquals(0, db.count("select count(*) from gift_handover where application_id=?", claim));
    assertEquals(before, db.count("select count(*) from gift_notice where listing_id=?", id));
    assertEquals(claim, call(1, post("/api/v1" + url), null, 200, "failed-handover").get("applicationId").asLong());
  }


  @Test
  void detailActionsFollowActorPlanAndHandoverState() throws Exception {
    long id = publish();
    apply(2, id);
    String h = "/handovers/" + allocate(id);
    var path = "/api/v1" + h;
    send(2, h + "/plans", Map.of("meetingTime", "2098-01-01T12:00:00+08:00",
      "meetingPlace", "图书馆", "planVersion", 0), 200);
    var donor = call(1, get(path), null, 200, null).path("actions");
    var recipient = call(2, get(path), null, 200, null).path("actions");
    assertTrue(donor.path("confirm").asBoolean() && donor.path("complete").asBoolean());
    assertTrue(recipient.path("cancel").asBoolean() && recipient.path("propose").asBoolean());
    assertFalse(recipient.path("confirm").asBoolean() || recipient.path("complete").asBoolean());
    send(1, h + "/confirm", Map.of("planVersion", 1), 200);
    assertFalse(call(1, get(path), null, 200, null).path("actions").path("confirm").asBoolean());
    send(2, h + "/cancel", Map.of("reason", "无法到场"), 200);
    var closed = call(1, get(path), null, 200, null);
    assertEquals("无法到场", closed.path("cancelReason").asText());
    assertTrue(closed.path("actions").path("report").asBoolean());
    for (String action : List.of("propose", "confirm", "complete", "cancel", "chat")) {
      assertFalse(closed.path("actions").path(action).asBoolean());
    }
  }


  @Test
  @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
  void requestTraceContainsResultWithoutPrivateFields(org.springframework.boot.test.system.CapturedOutput log)
    throws Exception {
    long id = publish();
    String secret = "private-claim-text";
    var response = mvc.perform(post("/api/v1/claims").header("Authorization", "Bearer local-2")
      .header("Idempotency-Key", "private-key-" + id).contentType("application/json")
      .content(json.writeValueAsBytes(Map.of("listingId", id, "reason", secret)))).andReturn().getResponse();
    assertEquals(200, response.getStatus());
    String trace = response.getHeader("X-Request-Id");
    assertNotNull(trace);
    assertTrue(log.getOut().contains("request=" + trace + " operation=claim/" + id + " status=200 elapsedMs="));
    send(2, "/claims", Map.of("listingId", id, "reason", secret), 409);
    assertTrue(log.getOut().contains("operation=claim/" + id + " status=409"));
    String h = "/handovers/" + allocate(id);
    send(2, h + "/plans", Map.of("meetingTime", "2098-01-01T12:00:00+08:00",
      "meetingPlace", "private-meeting-place", "planVersion", 0), 200);
    assertFalse(log.getOut().contains(secret) || log.getOut().contains("private-key-")
      || log.getOut().contains("private-meeting-place") || log.getOut().contains("Bearer local-2"));
  }

  @Test
  void concurrentSubmissionsProduceOnlyOneApplication() throws Exception {
    long id = publish();
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var start = new java.util.concurrent.CyclicBarrier(2);
      java.util.concurrent.Callable<Integer> submit = () -> {
        start.await(5, java.util.concurrent.TimeUnit.SECONDS);
        return mvc.perform(post("/api/v1/claims").header("Authorization", "Bearer local-2")
          .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
          .content(json.writeValueAsBytes(Map.of("listingId", id)))).andReturn().getResponse().getStatus();
      };
      var a = pool.submit(submit);
      var b = pool.submit(submit);
      assertEquals(List.of(200, 409), java.util.stream.Stream.of(a.get(10, java.util.concurrent.TimeUnit.SECONDS),
        b.get(10, java.util.concurrent.TimeUnit.SECONDS)).sorted().toList());
      assertEquals(1, db.count("select count(*) from claim_application where listing_id=?", id));
    } finally {
      pool.shutdownNow();
    }
  }

}
