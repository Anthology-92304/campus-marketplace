# 用例追踪与执行记录

每行按独立 demo 数据创建测试，测试方法包含具体 SQL、时间输入及订单号变量。末列依据最终构建的断言。相关类位于 backend/src/main/java/campus/trade。需求分析均定位 2.3，接口与关系另见 docs/api.md、docs/matrix.md。测试样例 ID 由 MySQL 夹具生成，登录态由 demo 分配。
|需求 §5.2 / UC|详设|功能目标|前置与数据|步骤|预期|实现|方法|实测|
|---|---|---|---|---|---|---|---|---|
|5.2.1 UC-B01|4.2.3|审核与版本|独立卖家、审核员|发布后编辑、拒审、改后重审及撤架、重上架、删除|旧版不可见，非卖家及锁定时禁止改动|ItemService|publish listingLifecycle catalogueRights|通过，断言成立|
|5.2.2 UC-B02|4.2.3|商品检索|同分类两件不同价，含未审核品|关键词、分类、区间、价格排序、换页、查看资料|按过滤结果返回，公开资料受控|Api ItemService|orderFiltersAndQueue catalogueRights|通过，断言成立|
|5.2.3 UC-B03|4.2.4|咨询、意向及接单|两买家排队，同一商品|重复提交、接单、协商中撤回、拒绝、直接咨询建单|仅队首可转协商，撤回后下一位生效|IntentService ConversationService|queue simultaneousQueue orderFiltersAndQueue beforeAndAfterPlan|通过，断言成立|
|5.2.3 UC-B03|4.2.5|并发及响应丢失|在售商品，已确认会话方案|争抢商品、同消息双发，重放已提交请求|仅一单一锁，原编号返回|TradeService|doubleOrder sameMessageLostResult|通过，断言成立|
|5.2.3 UC-B03|4.2.5|方案关联及作废|链接生成后锁失败、作废返回未明|恢复原作废、作废意图与建单任务交错|失效链接不再补单，未提交入口拒付|TradeService Recovery|staleVoid concurrentVoidAndResume recovery linkUnknown|通过，断言成立|
|5.2.3 UC-B03|4.2.4|重购资格|上次单已关闭，旧消息早于关闭时间|尝试复用旧意愿，再由买家重新表达并议价|仅关单后针对该单的重新意愿有效|ConversationService|staleRenew beforeAndAfterPlan|通过，断言成立|
|5.2.4 UC-B04|4.2.8|待答复禁止新扣款|原指令登记未送出，用户申请取消|恢复线程读取原指令，核实是否发出|冻结未发指令，保留锁定和原申请|Funds PaymentAdapter|paymentDuringReply unresolvedBeforeDeadline|通过，断言成立|
|5.2.4 UC-B04|4.2.7|拒绝后的查账|模拟渠道未明，取消被拒|尝试重复付款和取消，再核实未扣款并付款|未明保留锁主，查明后沿用原链接与原期限|Funds Cancellation|unknownRejected unresolvedThenAbsent retryUnpaid|通过，断言成立|
|5.2.4 UC-B04|4.2.8|已到期和失败|待答复或原支付未明|核实失败、到期未付、回调与超时竞争|未明不关闭，明确失败或超时关闭且隔离新锁|Funds Recovery|explicitFailureWhileWaiting expiryWithUnresolved expiryAndCallback refundAfterNewLink|通过，断言成立|
|5.2.4 UC-B04|4.2.7|付款与取消竞争|有效期内到账，取消已发起|先答复及先回调分别同意、拒绝，再并发执行|退款取消或待交接，锁转交易仅一次|Cancellation Funds|doubleOrder|通过，断言成立|
|5.2.4 UC-B04|4.2.6|履约及异议|线下、线上首存及重复提交|交接、越权和无证据异议、计时暂停恢复、到期确收|线下直接完成，线上首存起 72 小时，恢复剩余时间|Fulfillment Disputes Cases|delivery ownerAndWindow resumeInspection emptyProof screenshotNotReusable|通过，断言成立|
|5.2.4 UC-B04|4.2.7|退货核实|已实际交接、异议处理后同意取消|提交凭证，卖家确认或平台核实、补证、复核及跨申请重放|未确认不退款，复核人隔离，未退回恢复异议处理|Cancellation Disputes|returns reviewDifferentAdministratorAndRequest contradictoryConclusion unknownReturnAndAdmin|通过，断言成立|
|5.2.4 UC-B04|4.2.8|放款归属及冲突|已付正在验货|变更占用归属、竞争确收和退款、渠道成功后触发本地回滚|校验归属后才放款，恢复复用原操作|Funds Fulfillment|ownershipBeforeRelease settlementRollback payoutReplayed receiptReleaseGuards|通过，断言成立|
|5.2.4 UC-B04|4.2.7|普通取消与交付|声明冲突或线下已交付|拒绝无凭证交接、申请取消、管理员核实及取消|实际交付限制普通取消，线下无平台售后|Cancellation Fulfillment|resumeAfterLocalRollback settlementRollback|通过，断言成立|
|5.2.4 UC-B04|4.2.8|额外实扣与重放|旧交易关闭或已收款|实扣后独立退款及重复通知|保留终态及当前锁主，逐流水退款|Funds|failedThenDebited lateBankAfterTerminal extraVerified repeatedRefundAndStaleFailure|通过，断言成立|


## 补充联调

|编号|前置和输入|步骤及预期|观测结果|
|---|---|---|---|
|HTTP01～05，B01～04|空演示库，卖家、买家、审核员，公开价 38 元、成交价 35 元|运行 scripts/smoke.mjs。审核后会话确认，其中一条走意向。线上确收及线下交接完成。未付取消、未交接退款和举证退货均应取消|通过，两笔已完成，三笔已取消。核对已付退款的原支付状态、在售及退货上传后的处理中状态，见 http8.log|
|R01～03，B03|独立库，三组确认记录|运行 RestartProbe，模拟渠道生成后、提交后、作废中止，清空进程内存，再由新 JVM 定时恢复|通过。原进程 94192 强停退出 83，核验进程 39616 退出 0。逐笔比对原指令、原链接、正式交易及锁主或无单无锁|
|UI01，B01～04|打包 H5，演示买家和脚本商品|执行 ui8.cjs，筛选空结果、检索、详情、咨询及发送、取消和完成详情、离线、恢复、重载、错误链接|通过。终态暂停提示断言、会话消息及恢复见 ui8-final.log，错误链接按页面文字核读|
|UI02，B04|acceptance-fixture.mjs 创建线上待付款、线下待交接及线上待确认收货三笔|运行 order-ui.cjs。空异议及取消输入检查、买家支付、申请、切卖家同意退款、无效凭证提交和我的商品|9 个界面检查点通过。preserve 断言保留表单返回按钮，未实际重传文件|
|UI03，B03/04|有效链接、买家及非买家|link-check.mjs，卖家访问、买家登录、链接付款、再访问|通过，卖家被拒，付款后待交接，原链接失效。错误请求检查只断言拒绝|
