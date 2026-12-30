// Run from repo root against an isolated demo database only.
import assert from "node:assert/strict";
import { catalog } from "./catalog.mjs";
import { readFileSync } from "node:fs";
const base = process.env.DEMO_API || "http://127.0.0.1:8080/api/v1";
async function api(token, path, b) {
  const form = b instanceof FormData;
  const r = await fetch(base + path, {
    method: b ? "POST" : "GET",
    headers: {
      Authorization: token,
      "Idempotency-Key": crypto.randomUUID(),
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
for (const scenario of ["线下","咨询","线上","异议"]) {
const {file, name, category, description} = catalog[scenario];
const f = new FormData();
f.append(
  "file",
  new Blob([readFileSync("mini/src/static/"+file+".jpg")], { type: "image/jpeg" }),
  file+".jpg",
);
const { ref } = await api(seller, "/demo/files", f);
  const paymentMethod = scenario === "线下" ? "线下" : "线上";
  const { itemId } = await api(seller, "/items", {
    images: [ref],
    name, description, category,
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
  await api(buyer,chat+"/messages",{type:"text",text:"你好，还在售吗？"})
  await api(seller,chat+"/messages",{type:"text",text:"在的，明天可以在图书馆交接。"})
  if (scenario==="咨询") continue
  const { messageId } = await api(seller, chat + "/messages", {
    type: "plan",
    price: "35",
    paymentMethod,
    time:"2026-12-31T10:30:00+08:00",
    location:"图书馆一楼",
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

  console.log(scenario, order.tradeId);
  if (scenario === "异议") {
    await api(buyer, path + "/payments", {
      ref: order.paymentLink.split("=")[1],
    });
    await api(seller, path + "/handover", {
      actualHandoverTime: new Date().toISOString(),
      actualHandoverLocation: "图书馆",
      handoverImages: [ref],
    });
  }
}

