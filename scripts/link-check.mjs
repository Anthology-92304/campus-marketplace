import serveBundle from "./h5-local.cjs";
// Run from repo root against an isolated demo database only.
import assert from "node:assert/strict";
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
const f = new FormData();
f.append(
  "file",
  new Blob([readFileSync("mini/src/static/books.jpg")], { type: "image/jpeg" }),
  "books.jpg",
);
const { ref } = await api(seller, "/demo/files", f);
for (const scenario of ["线上"]) {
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

  if (!online) continue;
  const linkRef = order.paymentLink.split("=")[1];
  const url = "/payment-links/" + linkRef;
  const info = await api(buyer, url);
  assert.equal(info.tradeId, order.tradeId);
  await assert.rejects(api(seller, url));
  console.log("PASS buyer resolve and seller denial");
  const u = (P) => P + "#/pages/trade/index?ref=" + encodeURIComponent(linkRef);
  const { chromium } = await import("node:module").then((m) =>
    m.createRequire(import.meta.url)("playwright"),
  );
  const b = await chromium.launch({
    executablePath: process.env.EDGE_BIN,
  });
  try {
    const p = await b.newPage({ viewport: { width: 390, height: 844 } });
    p.setDefaultTimeout(4500);
    await serveBundle(p,new URL("/",base).href);
    await p.goto(u(new URL("/",base).href));
    const click = async (s) => p.getByText(s, { exact: true }).first().click();
    await click("陈屿");
    await p.waitForTimeout(600);
    await click("立即付款");
    await click("确认模拟付款");
    await p.waitForTimeout(700);
    console.log((await p.locator("body").innerText()).slice(0, 158));
    await p.getByText("待双方交接", { exact: false }).first().waitFor();
    assert.equal(
      (await api(buyer, "/trades/" + order.tradeId)).status,
      "待交接",
    );
    await assert.rejects(api(buyer, url));
    console.log("PASS H5 buyer login by ref, paid, reused link denied");
  } finally {
    await b.close();
  }
  break;
}
