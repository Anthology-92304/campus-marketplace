if (!process.env.TRADE_DB_USER || !/^trade_[a-z0-9_]+_http$/.test(process.env.DEMO_DB || "")) throw Error("Set TRADE_DB_USER and isolated DEMO_DB (trade_*_http)");
import {catalog} from "./catalog.mjs";
import assert from "node:assert/strict";
import {execFileSync} from "node:child_process";
import {readFileSync} from "node:fs";
const base=process.env.DEMO_API || "http://127.0.0.1:8080/api/v1";
async function api(path,user="",body,method=body?"POST":"GET"){
 const form=body instanceof FormData;
 const r=await fetch(base+path,{method,headers:{Authorization:user,"Idempotency-Key":crypto.randomUUID(),...(form?{}:{"Content-Type":"application/json"})},body:form?body:JSON.stringify(body)});
 const j=await r.json();assert.ok(r.ok,path+" "+j.msg);return j.data??j;
}
const login=async id=>(await api("/demo/login/"+id,"",{})).token;
const admin=await login(105), seller=await login(101), tester=await login(103);
const db=()=>JSON.parse(execFileSync("mysql",["-u"+process.env.TRADE_DB_USER,"-h","127.0.0.1","-P"+(process.env.MYSQL_PORT||3306),"--default-character-set=utf8mb4","-BNr",process.env.DEMO_DB,"-e","select json_arrayagg(json_object('itemId',itemId,'name',name,'category',category,'description',description,'images',images,'contentVersion',contentVersion,'visibilityStatus',visibilityStatus,'saleStatus',saleStatus)) from item join sale_listing using(itemId) where deletedAt is null"],{encoding:"utf8"}));
const rows=db(), publicRows=rows.filter(x=>x.visibilityStatus==="公开"&&x.saleStatus==="在售");
const compare=(r,d)=>{for(const k of Object.keys(d))assert.deepEqual(r[k],d[k],d.itemId+" "+k)};
const mine=(await api("/items/mine?size=100",seller)).items;
for(const row of rows){
 const spec=Object.values(catalog).find(x=>row.name.startsWith(x.name));
 assert.equal(row.category,spec.category);
 if(spec.file!=="books")assert.equal(row.description,spec.description);
 compare(mine.find(x=>x.itemId===row.itemId),row);
 const pic=await fetch(base+"/demo/files/"+row.images[0],{headers:{Authorization:seller}});
 assert.deepEqual(Buffer.from(await pic.arrayBuffer()),readFileSync("mini/src/static/"+spec.file+".jpg"));
}
console.log("mine + DB + image bytes",rows.length);
for(const row of publicRows)compare(await api("/items/"+row.itemId),row);
for(const category of ["","学习资料","生活用品","数码电器","其他"])
 for(const keyword of ["","陶瓷水杯","冲泡咖啡"]){
 const got=await api("/items?"+new URLSearchParams({category,keyword,size:100}));
 const expected=publicRows.filter(x=>(!category||x.category===category)&&(x.name+" "+x.description).includes(keyword));
 assert.equal(got.total,expected.length);
 for(const row of expected)compare(got.items.find(x=>x.itemId===row.itemId),row);
 console.log(category||"全部",keyword||"*",got.total);
}
const f=new FormData();
f.append("file",new Blob([readFileSync("mini/src/static/cup.jpg")],{type:"image/jpeg"}),"cup.jpg");
const images=[(await api("/demo/files",tester,f)).ref];
const name="白瓷杯测试"+crypto.randomUUID().slice(0,6);
let id,version;
try{
 for(const [category,description] of [["其他","白瓷咖啡杯，带杯柄。"],["生活用品","白色陶瓷杯，可用于饮水。"]]){
 const input={name,category,description,images,originalPrice:"25",conditionLevel:"全新",orderAcceptanceMode:"自主选择"};
 const res=id?await api("/items/"+id,tester,{...input,contentVersion:version},"PATCH"):await api("/items",tester,input);
 id=res.itemId;version=res.contentVersion;
 assert.equal(version,category==="其他"?1:2);
 const check=async status=>{
 const row=db().find(x=>x.itemId===id);
 compare(row,{category,description,visibilityStatus:status,contentVersion:version});
 compare((await api("/items/mine",tester)).items.find(x=>x.itemId===id),row);
 assert.equal((await api("/items?keyword="+name)).total,status==="公开"?1:0);
 if(status==="公开")compare(await api("/items/"+id),row);
 console.log(id,version,status,category,description);
 };
 await check("待审核");
 await api("/items/"+id+"/review",admin,{approve:true,contentVersion:version});
 await check("公开");
 }
}finally{if(id)await api("/items/"+id,tester,{contentVersion:version},"DELETE")}
assert.equal(db().length,rows.length);
console.log("PASS: test record logically removed");
