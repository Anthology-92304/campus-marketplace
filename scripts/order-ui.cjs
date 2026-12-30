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
    await require("./h5-local.cjs")(p,root);
    await p.goto(root);
    await wait();
    await click("登录", false);
    await click("陈屿");

    const show = async () =>
      console.log(
        (await read()).replaceAll(String.fromCharCode(10), " ").slice(0, 175),
      );
    const select = async (status) => {
      await click("我的订单");
      await click(status);
    };
    await select("待确认收货");
    await see("提出异议", "inspection");
    await click("提出异议");
    await click("确定");
    await see("请填写", "proofGuard");
    await click("返回");
    await select("待付款");
    await click("打开专属付款链接");
    await click("确认模拟付款");
    await see("模拟付款", "debit");
    await see("待交接", "paid");
    await click("申请取消");
    await click("确定");
    await see("请声明", "declaration");
    await click("未交付");
    await p.locator("textarea").last().fill("课程冲突");
    await click("确定");
    await see("取消处理中", "asked");
    await click("陈屿 ·", false);
    await click("林晓");
    await select("取消处理中");
    await click("答复取消");
    await click("未交付");
    await click("同意取消");
    await click("确定");
    await see("已取消", "refunded");
    await click("我的订单");
    await click("待交接");
    await click("提交交接凭证");
    await click("确定");
    await see("返回", "preserve");
    await click("返回");
    await click("我的商品");
    await see("编辑", "mylist");
    assert.deepEqual(fail, []);
  } finally {
    await b.close();
  }
})().catch((e) => {
  console.error(e.message);
  process.exitCode = 1;
});
