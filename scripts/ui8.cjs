// Demo H5, Edge, after smoke; no screenshots of session storage or credentials.
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");
(async () => {
  const b = await chromium.launch({
    executablePath:
      process.env.EDGE_BIN,
  });
  try {
    const p = await b.newPage({ viewport: { width: 390, height: 844 } }),
      fail = [];
    p.on("pageerror", (e) => fail.push(e.message));
    p.setDefaultTimeout(3200);
    const root = "http://127.0.0.1:8080/";
    const wait = () => p.waitForTimeout(420),
      read = () => p.locator("body").innerText();
    const click = async (v, e = true) => {
      await p.getByText(v, { exact: e }).first().click();
      await wait();
    };
    const see = async (v, n) => {
      await p.getByText(v, { exact: false }).first().waitFor();
      if (process.env.SHOTS)
        await p.screenshot({ path: path.join(process.env.SHOTS, n + ".png") });
      console.log("PASS", n, v);
    };
    await p.goto(root);
    await wait();
    await click("登录", false);
    await click("陈屿");
    await see("交易广场", "B01");
    await click("筛选");
    await p.locator("input").first().fill("完全不匹配的检索词");
    await click("搜索");
    await see("暂无", "empty");
    await p.locator("input").first().fill("软件工程教材");
    await click("搜索");
    await click("软件工程教材");
    await see("直接咨询", "B02");
    await click("查看卖家资料");
    await see("林晓", "seller");
    await click("返回商品");
    await click("直接咨询");
    const phrase = "周五取货" + Date.now();
    await p.locator("input").last().fill(phrase);
    await click("发送");
    await see(phrase, "B07");
    await click("我的订单");
    await click("已取消");
    assert.ok(!(await read()).includes("验货已暂停"));
    await see("已取消", "cancelled");
    await click("我的订单");
    await click("已完成");
    await see("已完成", "completed");
    assert.ok(!(await read()).includes("提出异议"));
    await click("我的订单");
    await p.context().setOffline(true);
    await click("我买的");
    await see("连接失败", "network");
    await p.context().setOffline(false);
    await click("我买的");
    await see("软件工程教材", "refresh");
    await p.reload();
    await wait();
    await see("陈屿", "session");
    await p.goto(root + "#/pages/trade/index?ref=bad-ref");
    await p.reload();
    await wait();
    console.log("badRef", (await read()).slice(0, 55));
    assert.deepEqual(fail, []);
  } finally {
    await b.close();
  }
})().catch((err) => {
  console.error(err.message);
  process.exitCode = 1;
});
