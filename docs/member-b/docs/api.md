# V0.3 · UC-B04 交易异议契约

POST /api/v1/trades/{id}/disputes 沿用 Authorization、Idempotency-Key 及 operation=提交异议、note、images。买家有效请求返回 tradeId、disputeRequestId、inspectionPausedAt、progress=待建案。相同键重放原响应，新键冲突不得再建。GET /api/v1/trades/{id} 回读未决请求的 disputeProgress、disputeRequestId 及可空或缺省的 complaintId。建案失败无需重提。受理和继续履约仍经 demo 管理 decision 入口按 complaintId 办理。无案件号时等待补建。正式平台按请求号查询或创建，禁止转发证据给无权用户。

---

# 二手交易 HTTP 接口

服务根路径为 http://127.0.0.1:8080/api/v1 。除公开商品、演示登录外传 Authorization 请求头，值为演示登录返回的 token。业务写入传 Idempotency-Key（每个不同请求一个 UUID，网络重发沿用原键和原请求体）。建单、资金及确收还按业务编号去重。业务响应为 {code,msg,data}，成功 code 为 0。演示端点返回直接对象。参数错误 400，身份或权限错误 401/403，不可见或不存在 404，状态冲突 409。交付冲突 409 HANDOVER_CONFLICT 表示答复已保存，data.complaintId 为核查案件，不再重发取消。金额输入为十进制元字符串，渠道按整数分；时间输入含时区，如 2026-12-27T12:00:00+08:00，数据库业务时间使用上海时区。

## 商品与咨询

|方法及路径|参数与结果|
|---|---|
|POST /items|name, category, description, images（引用数组）, originalPrice, conditionLevel, orderAcceptanceMode（排队接单或自主选择）。返回 itemId、listingId、contentVersion、visibilityStatus|
|PATCH /items/{id}，DELETE /items/{id}|带 contentVersion。编辑附变动字段并重新送审，删除为逻辑删除|
|POST /items/{id}/publish 或 /withdraw|卖家提交 contentVersion，上架或下架|
|GET /items 或 /items/mine|keyword, category, conditionLevel, minPrice, maxPrice, sort=asc/desc, page, size。返回 total、items|
|GET /items/{id} 或 /items/{id}/seller|公开详情或卖家公开资料|
|POST /intents|itemId，可选 intendedPrice、handoverTime、handoverLocation、inquiryContent，返回 intentId、status|
|GET /intents 或 /items/{id}/intents|买家历史或卖家有效队列，canAccept 提示顺位|
|POST /intents/{id}/accept、/reject、/withdraw|拒绝可带 reason，其他传 {}。接受后打开会话|
|GET /conversations，POST /conversations|查询本人会话；以 itemId 和可选 intentId 创建或复用，返回 conversationId|
|GET /conversations/{id}/messages|可选 cursor（上一条 messageId）、size。按时间及编号顺序返回，不公开发链上下文|
|POST /conversations/{id}/messages|type=text 及 text；关单后买家重新表意传 renew=true。卖家 type=plan，传 price、paymentMethod（线上或线下）、time、location。返回 messageId|
|POST /conversations/{id}/confirm|买家传 messageId，返回 confirmedMessageId。同方案重复确认返回原编号|

## 订单

|方法及路径|参数与结果|
|---|---|
|POST /trades/offline 或 /trades/links|线下买家确认后调用，线上由卖家调用。itemId、conversationId、confirmedMessageId，可选 intentId。返回 tradeId、status；线上另有 paymentLink 等|
|GET /payment-links/{ref}|链接引用解析为本人有效待付款订单|
|POST /trades/{id}/payments|买家传 ref，金额取自订单。返回 operationId、result、mock|
|GET /trades/{id}/payment|支付状态与原截止时间、实际到账时间|
|GET /trades，GET /trades/{id}|列表 role=buyer/seller、status、page，每页 20 条。详情带 actions、快照和关联进度|
|POST /trades/{id}/handover|卖家传 actualHandoverTime、actualHandoverLocation、handoverNote、handoverImages；返回状态、验货期限|
|POST /trades/{id}/receipt|线上买家传 {}。结果未明时刷新订单，不能推断放款成功|
|GET 或 POST /trades/{id}/cancellations|历史或申请。申请传 reason、handoverStatus（已交付或未交付），返回 requestId|
|POST /cancellations/{requestId}/reply|另一方传 decision（同意或拒绝）和 handoverStatus|
|POST /trades/{id}/cleared|线下卖家确认双方自行清款，传 requestId|
|POST /trades/{id}/return-proof、/return-confirmation|均传当前 requestId；买家举证另传 returnTime、returnImages。卖家确认前不据上传自动退款|
|POST /trades/{id}/disputes|operation 为提交异议、补充证据、交付补证、退货核实、申请复核。附 note、images；原案传 complaintId，取消期间再传 requestId|
|POST /admin/trades/{id}/decision|演示管理员沿用案件号与申请号。operation 可为受理、继续履约、协商取消、交付已核实、交付未发生、交付待补证、核实从未交付、暂未证实、确认退回、最终未退回。复核须换人|

## 演示专用

GET /demo/users，POST /demo/login/{id}，POST /demo/files（multipart 的 file，JPG/PNG，返回 ref）。审核账户 GET /items/audit，POST /items/{id}/review 传 contentVersion 和 approve 布尔值；GET /admin/trade-cases 查询模拟案件。仅用于隔离本机演示。

管理员 POST /demo/scenario 传 {"action":"collect","result":"UNKNOWN"} 影响下一次同类模拟调用。action 可用 link、collect、refund、release；void 用于模拟一次作废中断。结果可设 FAILED、UNKNOWN 或 SUCCESS。POST /demo/resolve 传 operationId、result（SUCCESS 或 FAILED）核定未明的资金操作，可传 paidTime（上海本地 ISO 日期时间，不带偏移）。模拟额外扣款传原成功收款 operationId、extra=true、不同 providerRef、result=SUCCESS。POST /payments/callback 用 operationId 重放，额外扣款再传 extra 和 providerRef。回调从模拟渠道账本查证。模拟结果注入按进程生效，仅限独占演示环境。发链中断用 TradeTest.recovery 验证；没有真实渠道回调验签。完整请求链见 scripts/smoke.mjs。


POST /demo/resolve 的收款核查也可用 NOT_DEBITED，表示模拟通道确认原操作未实扣且不会再发。UNKNOWN 表示仍需核对。原取消被拒并查明有效期内未扣款时，保留原付款链接及截止时间。履约异议必须含说明和有权使用的凭证数组，平台核实意见写入 note。多个案件不得复用同一附件引用。

## Phase 11 只读字段与回查

- GET /intents 返回本人意向，images 为商品文件引用。存在关联订单时按创建时间、交易编号降序取最近一笔的 transactionPrice 和 handoverArrangement。无关联时展示意向金额与期望时间、地点。
- GET /demo/files/{ref} 使用 Authorization。公开商品图可匿名，私有图保留上传者、关联参与者和演示管理员校验。成功为图片二进制，未认证或越权返回 401 或 403。旧演示服务仍兼容 token 查询参数，正式接入前移除。
- GET /request-result 携带 Authorization 和原 Idempotency-Key，只读取本人的通用写请求回放记录。data.committed 为真时读取 data.result。未命中不能证明渠道未扣款。建单回读会话中对应确认消息的订单，付款、确收回读订单与资金进度。重连不自动重放关键交易。
- GET /demo/trades/{id}/cases 仅供本单参与者读取案件记录，证据按引用另行鉴权。
