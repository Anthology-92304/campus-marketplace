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
const [, buyer, admin] = await Promise.all(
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
// Supply a fresh online inspection order from fixture.mjs.
const id = process.argv[2];
assert.match(id || "", /^[0-9]+$/);
const path = "/trades/" + id;
const read = () => api(buyer, path);
const wait = ms => new Promise(resolve=>setTimeout(resolve,ms));
const original = await read();
assert.equal(original.status, "待确认收货");
const key = crypto.randomUUID();
const body = {operation:"提交异议",note:"核对交接情况",images:[(await api(buyer,"/demo/files",f)).ref]};
const post = () => api(buyer,path+"/disputes",body,key);
const first = await post();
assert.ok(first.disputeRequestId);
assert.deepEqual(await post(),first);
let paused = await read();
assert.equal(paused.status,"异议处理中");
assert.ok(paused.inspectionPausedAt);
for(let i=0;i<100 && !paused.complaintId;i++){await wait(100);paused=await read();}
assert.ok(paused.complaintId);
console.log("registered",id,first.disputeRequestId,paused.complaintId,paused.inspectionPausedAt);
await wait(Number(process.env.CAPTURE_MS || 0));
let deadline;
for (const operation of ["受理","受理","继续履约","继续履约"]) {
  await api(admin,"/admin"+path+"/decision",{operation,note:"核对双方交接证据",complaintId:paused.complaintId});
  const current = await read();
  if(operation==="受理") {
    assert.equal(current.inspectionPausedAt,paused.inspectionPausedAt);
    assert.equal(current.status,"异议处理中");
  } else {
    assert.equal(current.status,"待确认收货");
    assert.ok(!current.inspectionPausedAt);
    assert.ok(Date.parse(current.inspectionDeadline)>Date.parse(original.inspectionDeadline));
    if (deadline) assert.equal(deadline,current.inspectionDeadline);
    deadline=current.inspectionDeadline;
  }
  console.log(operation,current.status,current.inspectionDeadline);
  await wait(150);
}
