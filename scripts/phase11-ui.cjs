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
    const root = process.env.DEMO_ROOT || "http://127.0.0.1:18096/";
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
    await p.route("**/api/v1/items?**",route=>route.abort(),{times:1});
    await click("搜索");
    await see("加载失败","get-error");
    assert.doesNotMatch(await read(),/暂无记录|提交结果/);
    await click("加载失败",false);
    assert.doesNotMatch(await read(),/加载失败/);
    console.log("GET retry cleared error");
    await click("登录", false);
    await click("林晓");
    await click("我的订单");
    const target = process.argv[2];
    assert.match(target || "", /^\d+$/);
    await click("订单 " + target);
    await click("提交交接凭证");
    const location=p.locator("input:visible").last();
    await location.fill("教学楼西门");
    const upload=async()=>{
      const choose=p.waitForEvent("filechooser");
      await click("上传凭证");
      await (await choose).setFiles("mini/src/static/books.jpg");
      await wait();
    };
    await p.context().setOffline(true);
    await upload();
    await see("上传中断","offline");
    await p.context().setOffline(false);
    await upload();
    await see("已上传 1 张","retry");
    const requests=[];
    await p.route("**/trades/"+target+"/handover",async route=>{
      requests.push(route.request().headers()["idempotency-key"]);
      if (requests.length===1){
        const result=await route.fetch();
        assert.equal(result.status(),200);
        return route.abort("connectionreset");
      }
      return route.continue();
    });
    if (process.env.DROP_LOOKUP) {
      await p.route("**/request-result*", route=>route.abort(), {times:1});
      await click("确定");
      await see("提交结果待核实","uncertain");
      assert.equal(await location.inputValue(),"教学楼西门");
      const checked=p.waitForResponse(r=>r.url().includes("/request-result") && r.status()===200);
      await p.context().setOffline(true);
      await wait();
      await p.context().setOffline(false);
      await checked;
      await wait();
      assert.doesNotMatch(await read(),/提交结果待核实|核查未完成/);
      assert.equal(requests.length,1);
      assert.deepEqual(fail, []);
      console.log("PASS reconnect reconciled write without replay",target);
      return;
    }
    await click("确定");
    console.log((await read()).slice(0,145));await see("交易完成","recovered");
    assert.equal(requests.length,1);
    await p.locator(".proof .mediaBody").first().click();
    await wait();
    await p.screenshot({path:path.join(process.env.SHOTS,"preview.png")});
    console.log("POST response lost, recovered without second POST");
    assert.deepEqual(fail, []);
  } finally {
    await b.close();
  }
})().catch((e) => {
  console.error(e.stack);
  process.exitCode = 1;
});
