if (!process.env.TRADE_DB_USER || !/^trade_[a-z0-9_]+_http$/.test(process.env.DEMO_DB || "")) throw Error("Set TRADE_DB_USER and isolated DEMO_DB (trade_*_http)");
// Run from repo root against an isolated demo database only.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
const base = process.env.DEMO_API || "http://" + (process.env.P11_HOST || "127.0.0.1:18096") + "/api/v1";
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

import {execFileSync} from "node:child_process";
const sql=q=>execFileSync("mysql",["-u"+process.env.TRADE_DB_USER,"-h","127.0.0.1","-P"+(process.env.MYSQL_PORT||3306),"--default-character-set=utf8mb4","-BN",process.env.DEMO_DB,"-e",q],{encoding:"utf8"}).trim();
const other=(await api("","/demo/login/103",{})).token;
async function picture(id,user,code=200) {
 const res=await fetch(base+"/demo/files/"+id,{headers:{Authorization:user}});
 const bytes=Buffer.from(await res.arrayBuffer());
 console.log("/demo/files/"+id,res.status,res.headers.get("content-type"),bytes.length);
 assert.equal(res.status,code);
 if(code===200){assert.equal(res.headers.get("content-type"),"image/jpeg");assert.deepEqual(bytes,readFileSync("mini/src/static/books.jpg"))}
}
async function twice(user,path,body) {
 const k=crypto.randomUUID(),a=await api(user,path,body,k),b=await api(user,path,body,k);
 assert.deepEqual(a,b);return a;
}
for(const finish of ["release","refund","return"]){
 const name="软件工程教材 P11-"+crypto.randomUUID().slice(0,8);
 const count=()=>sql("select count(*) from item join sale_listing using(itemId) where name='"+name+"'");
 console.log(name,"before",count());
 const {itemId}=await twice(seller,"/items",{images:[ref],name,description:"课本",category:"学习资料",originalPrice:"38",conditionLevel:"全新",orderAcceptanceMode:"排队接单"});
 assert.equal(count(),"1");
 await api(admin,"/items/"+itemId+"/review",{contentVersion:1,approve:true});
 await picture((await api(buyer,"/items/"+itemId)).images[0],"");
 const {intentId}=await twice(buyer,"/intents",{itemId});
 assert.equal((await api(buyer,"/intents",{itemId})).intentId,intentId);
 await api(seller,"/intents/"+intentId+"/accept",{});
 const {conversationId}=await api(buyer,"/conversations",{itemId,intentId});
 const chat="/conversations/"+conversationId;
 const {messageId}=await api(seller,chat+"/messages",{type:"plan",price:"35",paymentMethod:"线上",time:"明天",location:"校门"});
 const {confirmedMessageId}=await api(buyer,chat+"/confirm",{messageId});
 const link=()=>api(seller,"/trades/links",{confirmedMessageId,conversationId,itemId,intentId});
 const {tradeId,paymentLink}=await link();assert.equal((await link()).tradeId,tradeId);
 const path="/trades/"+tradeId;
 const counts=()=>sql("select (select count(*) from purchase_intent where listingId=s.listingId),(select count(*) from trade where listingId=s.listingId),(select count(*) from pending_payment where tradeId="+tradeId+"),(select count(*) from trade_cancellation where tradeId="+tradeId+") from sale_listing s where itemId="+itemId);
 console.log(tradeId,"intent/trade/payment/cancel",counts());assert.equal(counts(),"1	1	1	0");
 const pay=()=>api(buyer,path+"/payments",{ref:paymentLink.split("=")[1]});
 const repeat=async fn=>{await fn();try{await fn()}catch(e){assert.match(e.message,/409|400|已|状态|403/);console.log("duplicate rejected",e.message.slice(0,84))}};
 const replay=async action=>{
 const operationId=sql("select operationId from payment_operation where tradeId="+tradeId+" and action='"+action+"'");
 assert.ok(operationId&&!operationId.includes("\n"));
 for(let i=0;i<2;i++)await api(admin,"/payments/callback",{operationId});
 };
 await repeat(pay);await replay("collect");
 let complaintId;
 if(finish!=="refund"){
 const proof=(await api(seller,"/demo/files",f)).ref;
 await picture(proof,seller);
 const body={actualHandoverTime:new Date().toISOString(),actualHandoverLocation:"校门",handoverImages:[proof]};
 const a=await api(seller,path+"/handover",body);
 await new Promise(r=>setTimeout(r,1100));
 const b=await api(seller,path+"/handover",body);
 assert.ok(a.inspectionDeadline);assert.equal(a.inspectionDeadline,b.inspectionDeadline);
 const diff=sql("select timestampdiff(second,firstHandoverSubmitTime,inspectionDeadline),json_length(handoverImages) from trade where tradeId="+tradeId);
 console.log(a.inspectionDeadline,b.inspectionDeadline,diff);assert.equal(diff,"259200	1");
 await picture((await api(buyer,path)).handoverImages[0],buyer);
 await picture(proof,"",401);await picture(proof,other,403);
 }
 if(finish==="release"){
 await repeat(()=>api(buyer,path+"/receipt",{}));await replay("release");
 }else{
 const handoverStatus=finish==="return"?"已交付":"未交付";
 if(finish==="return"){
 const images=[(await api(buyer,"/demo/files",f)).ref];
 const registration=await api(buyer,path+"/disputes",{operation:"提交异议",note:"与描述不符",images});
 assert.ok(registration.disputeRequestId);
    for(let attempt=0;attempt<100;attempt++){
      const state=await api(buyer,path);
      assert.equal(state.status,"异议处理中");
      if(state.complaintId){complaintId=state.complaintId;break;}
      await new Promise(resolve=>setTimeout(resolve,100));
    }
    assert.ok(complaintId);
    for(const operation of ["受理","协商取消"])await api(admin,"/admin"+path+"/decision",{operation,note:"核实证据",complaintId});
 await picture(images[0],admin);await picture(images[0],other,403);
 }
 const {requestId}=await twice(buyer,path+"/cancellations",{reason:"行程冲突",handoverStatus});
 await twice(seller,"/cancellations/"+requestId+"/reply",{decision:"同意",handoverStatus});
 if(finish==="return"){
 const proof=(await api(buyer,"/demo/files",f)).ref;
 await api(buyer,path+"/return-proof",{requestId,returnTime:new Date().toISOString(),returnImages:[proof]});
 await picture((await api(seller,path)).returnImages[0],seller);await picture(proof,other,403);
 await api(seller,path+"/return-confirmation",{requestId});
 }
 await replay("refund");
 }
 const state=sql("select t.status,s.saleStatus,p.paymentStatus,group_concat(concat(action,':',result) order by action) from trade t join sale_listing s using(listingId) join pending_payment p using(tradeId) join payment_operation o using(tradeId) where t.tradeId="+tradeId+" group by t.status,s.saleStatus,p.paymentStatus");
 console.log(finish,counts(),state);
 assert.equal(counts(),"1	1	1	"+(finish==="release"?0:1));
 assert.equal(state,finish==="release"?"已完成	已售出	已支付	collect:SUCCESS,release:SUCCESS":"已取消	在售	已支付	collect:SUCCESS,refund:SUCCESS");
}
