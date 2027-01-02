// Run from repo root against an isolated demo database only.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
const base = process.env.DEMO_API || "http://127.0.0.1:8080/api/v1";
async function api(token, path, b, key = crypto.randomUUID()) {
  const form = b instanceof FormData;
  const r = await fetch(base + path, {
    method: b ? "POST" : "GET",
    headers: {
      Authorization: token,
      "Idempotency-Key": key,
      ...(form ? {} : { "Content-Type": "application/json" }),
    },
    body: form ? b : JSON.stringify(b),
  });
  const v = await r.json();
  assert.ok(r.ok, path + " " + JSON.stringify(v));
  return path.startsWith("/demo/") ? v : v.data;
}
const [seller, buyer, admin] = await Promise.all(
  [101, 102, 105].map(
    async (i) => (await api("", "/demo/login/" + i, {})).token,
  ),
);
const f = new FormData();
f.append(
  "file",
  new Blob([readFileSync("mini/src/static/books.jpg")], { type: "image/jpeg" }),
  "books.jpg",
);
const { ref } = await api(seller, "/demo/files", f);
for (const scenario of ["线上", "线下", "未付取消", "未交付退款", "退货退款"]) {
  const paymentMethod = scenario === "线下" ? "线下" : "线上";
  const { itemId } = await api(seller, "/items", {
    images: [ref],
    name: "软件工程教材",
    description: "课本",
    category: "学习资料",
    originalPrice: "38.00",
    conditionLevel: "全新",
    orderAcceptanceMode: "排队接单",
  });
  await api(seller, "/items/mine");
  await api(admin, "/items/audit");
  await api(admin, "/items/" + itemId + "/review", {
    contentVersion: 1,
    approve: true,
  });
  await api(buyer, "/items/" + itemId);
  if (scenario === "退货退款") {
    const { intentId } = await api(buyer, "/intents", { itemId });
    await api(seller, "/intents/" + intentId + "/accept", {});
  }
  const { conversationId } = await api(buyer, "/conversations", { itemId });
  const chat = "/conversations/" + conversationId;
  const { messageId } = await api(seller, chat + "/messages", {
    type: "plan",
    price: "35",
    paymentMethod,
    time: "明天",
    location: "校门",
  });
  const { confirmedMessageId } = await api(buyer, chat + "/confirm", {
    messageId,
  });
  const messages = await api(
    buyer,
    chat + "/messages?cursor=" + messageId + "&size=1",
  );
  assert.equal(messages[0].messageId, confirmedMessageId);
  assert.ok(!("linkAttempts" in messages[0].content));
  const online = paymentMethod === "线上";
  const order = await api(
    online ? seller : buyer,
    online ? "/trades/links" : "/trades/offline",
    { confirmedMessageId, conversationId, itemId },
  );
  const path = "/trades/" + order.tradeId;
  const original = await api(buyer, path);
  assert.equal(original.conversationId, conversationId);
  const summaries = await api(buyer, "/conversations");
  const summary = summaries.find(x => x.conversationId === conversationId);
  assert.ok(summary.peer && summary.images.length && summary.latest && summary.lastMessageTime);
  assert.equal(summary.listedPrice, 38);
  if (online) {
    const duplicate = await api(seller, "/trades/links", {confirmedMessageId, conversationId, itemId});
    assert.equal(duplicate.paymentLink, order.paymentLink);
    const resolved = await api(buyer, "/payment-links/" + order.paymentLink.split("=")[1]);
    assert.equal(resolved.tradeId, order.tradeId);
    assert.equal(resolved.mock, true);
  }
  async function cancel(handoverStatus) {
    const key=crypto.randomUUID(), input={reason:"行程冲突",handoverStatus};
    const apply=()=>api(buyer,path+"/cancellations",input,key);
    const initial=await apply(), {requestId}=initial;
    const replyKey=crypto.randomUUID();
    const answer=()=>api(seller,"/cancellations/"+requestId+"/reply",{decision:"同意",handoverStatus},replyKey);
    const reply=await answer();
    assert.deepEqual(await apply(),initial);
    assert.deepEqual(await answer(),reply);
    const saved=await api(buyer,"/request-result",undefined,key);
    assert.equal(saved.committed,true);
    assert.deepEqual(saved.result,initial);
    return requestId;
  }
  if (online && scenario !== "未付取消")
    await api(buyer, path + "/payments", {
      ref: order.paymentLink.split("=")[1],
    });
  if (["未付取消", "未交付退款"].includes(scenario)) {
    await cancel("未交付");
    assert.equal((await api(buyer, path)).status, "已取消");
    assert.equal(
      (await api(buyer, path + "/payment")).paymentStatus,
      scenario === "未付取消" ? "已取消" : "已支付",
    );
    assert.equal((await api(buyer, "/items/" + itemId)).saleStatus, "在售");
    console.log(scenario, "已取消");
    continue;
  }
  assert.equal((await api(buyer, path)).status, "待交接");
  const proofBody = {
    actualHandoverTime: new Date().toISOString(),
    actualHandoverLocation: "校门",
    handoverImages: [ref],
  };
  const first = await api(seller,path+"/handover",proofBody);
  const again = await api(seller,path+"/handover",proofBody);
  assert.equal(first.inspectionDeadline,again.inspectionDeadline);
  if (scenario === "退货退款") {
    const registration = await api(buyer, path + "/disputes", {
      operation: "提交异议",
      note: "与描述不符",
      images: [(await api(buyer, "/demo/files", f)).ref],
    });
    let complaintId;
    assert.ok(registration.disputeRequestId);
    for(let attempt=0;attempt<100;attempt++){
      const state=await api(buyer,path);
      assert.equal(state.status,"异议处理中");
      if(state.complaintId){complaintId=state.complaintId;break;}
      await new Promise(resolve=>setTimeout(resolve,100));
    }
    assert.ok(complaintId);
    for (const operation of ["受理", "协商取消"])
      await api(admin, "/admin" + path + "/decision", {
        operation,
        note: "核对交接及买家证据",
        complaintId,
      });
    const requestId = await cancel("已交付");
    const proof = await api(buyer, "/demo/files", f);
    await api(buyer, path + "/return-proof", {
      requestId,
      returnTime: new Date().toISOString(),
      returnImages: [proof.ref],
    });
    assert.equal((await api(buyer, path)).status, "取消处理中");
    if (process.env.PHASE9_REVIEW === "1") {
      const reviewer = (await api("", "/demo/login/106", {})).token;
      const context = {complaintId,requestId,note:"核对本次申请的退回证据"};
      const inspect = async token => (await api(token,"/admin/trade-cases")).find(c=>c.complaintId===complaintId);
      const decide = (token,operation) => api(token,"/admin"+path+"/decision",{...context,operation});
      const request = operation => api(buyer,path+"/disputes",{...context,operation});
      await request("退货核实");
      const current = await inspect(admin);
      assert.equal(current.requestId,requestId);
      assert.deepEqual(current.proof,[proof.ref]);
      assert.equal(current.applicant,"已交付");
      assert.equal(current.responder,"已交付");
      await decide(admin,"暂未证实");
      const reviewKey = crypto.randomUUID();
      const review = { ...context, operation:"申请复核" };
      const apply = () => api(buyer,path+"/disputes",review,reviewKey);
      const firstReview = await apply();
      const snapshot = await inspect(admin);
      assert.deepEqual(await apply(),firstReview);
      await assert.rejects(request("申请复核"),/409/);
      assert.deepEqual(await inspect(admin),snapshot);
      assert.equal((await api(buyer,path)).inspectionPausedAt,registration.inspectionPausedAt);
      assert.deepEqual((await inspect(admin)).choices,[]);
      await assert.rejects(decide(admin,"确认退回"),/403/);
      await assert.rejects(decide(buyer,"确认退回"),/403/);
      assert.ok((await inspect(reviewer)).choices.includes("确认退回"));
      assert.equal((await api(buyer,path)).status,"取消处理中");
      await decide(reviewer,"确认退回");
      const history = (await api(seller,"/demo"+path+"/cases")).data;
      assert.equal(history[0].history.at(-1).operation,"确认退回");
      console.log("复核权限、退货证据与双方案件进度通过");
    } else {
      await api(seller, path + "/return-confirmation", { requestId });
    }
    assert.equal((await api(buyer, path)).status, "已取消");
    assert.equal((await api(buyer, "/items/" + itemId)).saleStatus, "在售");
    console.log(scenario, "已取消");
    continue;
  }
  if (online) await api(buyer, path + "/receipt", {});
  assert.equal((await api(seller, path)).status, "已完成");
  console.log(paymentMethod, order.tradeId, "已完成");
}
