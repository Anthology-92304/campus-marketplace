# V0.3 · 用例追踪增量

需求 §4、§5.2、§5.5 → 分析 §2.3 → 详设 §3.2、§4.2、§4.5。下表沿用原编号作为历史索引。

|现用用例|实现与数据|本次证据|
|---|---|---|
|UC-P01、UC-P02（含旧 B02）|ItemService、item、广场与我的商品|catalog-test|
|UC-B01|出售配置、sale_listing|catalog-test、TradeTest|
|UC-B03|IntentService、ConversationService、purchase_intent、conversation|queue、smoke|
|UC-B04|TradeService、Disputes、DisputeRequests、Fulfillment、Funds、Cases、trade_dispute_request、订单详情 index.vue|T01～T18、smoke，详见 spec-v0.3-tests.md|

---

# 需求与代码追踪

后端相对 backend/src/main/java/campus/trade，前端为 mini/src/pages/trade/index.vue 的视图名。用例号对应分析 2.3，规约列依次为需求、概要、详细设计。验证仅指所列路径。公共能力均由演示替身支撑。

|用例编号|业务功能|规约位置|后端实现位置|前端页面|数据库表|测试用例|完成状态|
|---|---|---|---|---|---|---|---|
|UC-B01|发布、重新送审、上下架及删除|5.2.1 / 2.3、2.6 / 4.2.3|Api、ItemService、Common|发布商品、我的商品、审核|item、sale_listing|publish、listingLifecycle|本机通过，待正式审核与上传|
|UC-B02|筛选、公开资料及卖家|5.2.2 / 2.3、2.4 / 4.2.3|Api、ItemService|交易广场、商品详情、卖家资料|item、sale_listing|listingLifecycle、smoke|本机通过，待公共用户|
|UC-B03|提交、排队、撤回、接单、拒绝|5.2.3 / 2.3、2.6 / 4.2.4|ChatApi、IntentService|提交意向、我的意向、意向管理|purchase_intent、sale_listing|queue、simultaneousQueue、QueuePolicyTest|本机通过|
|UC-B03|咨询、方案、确认、重新协商|5.2.3 / 2.3 / 4.2.4|ConversationService、ChatApi|我的会话、站内会话、交易方案|conversation、conversation_message|late、smoke|本机通过，待公共会话集成|
|UC-B03|线上与线下建单、发链及补偿|5.2.3 / 2.3、2.5.4 / 4.2.5|OrderApi、TradeService、Recovery|站内会话、我的订单|trade、sale_listing、pending_payment、conversation_message|doubleOrder、recovery|已测竞争与重入，未杀进程|
|UC-B03|付款、超时、额外扣款及独立退款|5.2.3、4.4 / 2.5.4 / 4.2.8|Funds、PaymentAdapter、Recovery|订单详情|payment_operation、pending_payment、trade、sale_listing|payment、expiryAndCallback、extra、late、resumeAfterLocalRollback|模拟渠道已测|
|UC-B04|订单权限、交接及确收|5.2.4 / 2.3 / 4.2.6|OrderApi、Fulfillment、Funds|我的订单、订单详情、办理订单|trade、sale_listing、purchase_intent、payment_operation|sold、delivery、autoAndManual、deniedProofAndAccess|本机通过|
|UC-B04|取消答复、付款交叉与交付核查|5.2.4 / 2.3、2.7 / 4.2.7|CancelApi、Cancellation|申请取消、答复取消、交付补证|trade_cancellation、trade、pending_payment、demo_complaint|paymentDuringReply、unknownRejected、bothCancel、deliveryCheck|本机通过，待正式案件服务|
|UC-B04|异议、暂停及恢复|5.2.4 / 2.3 / 4.2.6～7|Disputes、Cases|提出异议、补充证据|trade、demo_complaint|receiptRace、resumeInspection|模拟管理员已测|
|UC-B04|核实退回、复核、退款|5.2.4 / 2.3、2.6 / 4.2.7～8|Cancellation、Disputes、Funds|提交退货凭证、确认收回、退货核实、申请复核|trade_cancellation、demo_complaint、payment_operation、sale_listing|returns、reviewDifferentAdministratorAndRequest、repeatedRefundAndStaleFailure、smoke|本机已测，未完整验证微信 UI|

阶段 8 以 [追踪表](acceptance/trace.md) 和 [实测明细](acceptance/tests.md) 为准。

## 冻结版补充追踪

|用例|需求与详设|后端|小程序|数据|证据与边界|
|---|---|---|---|---|---|
|UC-B01、02|5.2.1～2 / 4.2.5|ItemService、Api|发布、详情、广场、我的商品|item、sale_listing|catalog-test 发布及改版重审、用户真机核对|
|UC-B03|5.2.3 / 4.2.5、8|ChatApi、OrderApi、Funds|意向、会话、专属链接|purchase_intent、conversation_message、trade、pending_payment|phase11、link-check 本地模拟通过|
|UC-B04|5.2.4 / 4.2.6～8|Demo、OrderApi、CancelApi、Disputes|TradeImage、订单详情、clock.ts|demo_file、demo_complaint、request_replay、payment_operation|phase11-ui 丢响应及重连、用户反馈，正式服务未联调|
