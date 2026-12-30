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
    await click("确定");
    await see("网络中断","lost-response");
    assert.equal(await location.inputValue(),"教学楼西门");
    await click("确定");
    await see("已完成","recovered");
    assert.equal(requests.length,2);
    assert.ok(requests[0] && requests[0]===requests[1]);
    console.log("PASS repeated identical handover key");
    assert.deepEqual(fail, []);
  } finally {
    await b.close();
  }
})().catch((e) => {
  console.error(e.message);
  process.exitCode = 1;
});
