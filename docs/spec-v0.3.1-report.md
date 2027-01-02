# 成员 B 二手交易 · V0.3.1 增量适配与验证

**本地交易侧 PASS，组内和真机 WAIT。** 工作区 feature/trade-spec-v0.3，基准 620f490。沿用待评审 V0.3 工作树。本次增量涉及 11 个既有文件和两个新增文件，详见下表。与 HEAD 对照包含 V0.3 适配在内的 26 个已改文件和 11 个未跟踪文件，暂存区为空。业务类图、接口路径和库结构沿用原版。

## 审查依据

四册由 V0.3（2026-12-31）至 V0.3.1（2027-01-01），第五册按题头。按 Word 正文、表格段落和媒体对照，并核对精简修订清单与 docs/spec-v0.3-{impact,changes,integration,tests}.md。页码按随附清单的 PDF 页码，原始验收材料另存。用例编号沿用原文。

|文件|差异与定位|交易侧核对|
|---|---|---|
|1 需求规约|p20、35～38、41，UC-D03～07、一致性与防重复|物品出售与赠送共用展示资格。交易关注发布审核、交易受限、重试及投诉复核。回收权限、拒绝和改约归其他模块|
|2 需求分析规约|p30、36～37、49～50、61～63、83～85、89、92、94。媒体变化 6 幅，图 2-36、37、44、45、90、93|判断操作人当前权限，历史会话不授予受限商品新成交资格。赠品关闭与待选申请联动由赠送侧执行|
|3 概要设计规约|接口总则 p8、18、21～24；流程与数据 p31～32、54、75|按会话身份及角色权限读回结果。交易侧复用既有 request_replay，案件复核换键冲突。保留原商品决定与锁定归属|
|4 详细设计规约|4.2.2～8、4.5.3～7，p3、10～11、67～79、83、85、89、95。媒体变化图 4-22、24、27|审核与限制分开，投诉仅一次复核，先权限再重试。新增联调行归公共审核、赠送及回收。交易原 31 行保持历史映射|
|5 完整领域类图|版本文字更新，六幅图媒体内容相同|Item 与 SaleListing 原职责延续。机构登记方法及拒绝记录源图约束属回收侧|

修订清单第 1～3 项仅影响其他成员。第 4 项核对 B 展示及旧入口，第 5 项仅核对出售与赠送的边界，第 6 项覆盖交易写请求与结果恢复。原交易规则继续执行。24 小时付款与锁定、验货暂停及剩余时间、排队资格、成交价、交付、确收、取消、占用和资金终态沿用现有实现。

## 变更与职责

以下 Java 文件在 backend/src/main/java/campus/trade 下。

|位置|基线发现与适配|
|---|---|
|Db.java、TradeReplay.java（新增）|旧表只按人和原键锁定。现用 actor 加请求键和操作目标的两个定长摘要，规范化 JSON 对象键顺序，数组保持顺序。校验权限后比较参数，不同参数 409。原记录的重放与结果查询均检查操作者权限。事务内加锁回放，资金通道仍在事务外按原业务号续办。|
|Api.java、ChatApi.java|出售、审核、意向、会话与消息按操作和资源确定范围。会话成员、买卖身份、卖家归属及审核资格在返回前校验。|
|OrderApi.java|建单按会话和确认消息，付款、交接、确收按订单。保留确认消息唯一约束、资金业务号和渠道回查。原小程序写入已带键，旧工具直接调用这些入口也须带键。|
|CancelApi.java|取消、答复、证据、异议和决定走交易侧校验。保存取消处理后的首次答复和交付冲突信息，重放已保存结果时跳过推进。异议受理时序沿用 V0.3。|
|ItemService.java|已有公开、未删除、版本通过、在售联合过滤，详情和广场复用。限制物品不可利用下架和重新发布恢复公开。演示审核利用本人当前版本相同回执去重，避免重复通知。|
|ConversationService.java|旧会话发送方案和确认方案时复查展示资格。IntentService 的申请、咨询、接单及 TradeService.prepare 的新建单已核验公开资格。历史订单按原订单处理。|
|Disputes.java、Fulfillment.java|复核标志与申请写入同一处理上下文，核对现有案件历史，复核阶段禁止回退到可反复申请的暂未证实。卖家、原处理人及后续管理员沿用原操作边界。|
|backend/src/test/java/campus/trade/TradeTest.java、scripts/smoke.mjs|8 个新增 JUnit 方法和 HTTP 取消、答复、复核及回查断言。|

## 实测

独立回环 MySQL 8.4，34131，trade_v031_test、trade_v031_http、trade_v031_probe。demo 端口 18231。限制测试只在测试夹具模拟平台写入物品限制，权限撤销后恢复角色。没有手工调整订单或资金来满足结果。V0.3 既有 95 项与本次 8 项共 103 项，Maven clean package 成功，0 失败、错误或跳过。专项编号按场景计数。

|场景|实际验证与断言|判定|
|---|---|---|
|T01|scopedRetryAndRevocation、smoke，对象字段换序、相同复核请求重放，结果一致|PASS|
|T02|scopedRetryAndRevocation、originalCollectResponse，同键换决定或付款参数 HTTP 409|PASS|
|T03|postAndRecoveryRequireCurrentRole，撤销管理员权限后 POST 和 GET 均 403|PASS|
|T04|originalCollectResponse、smoke，已付款后原键再次付款返回首次响应，答复后原取消结果保持一致|PASS|
|T05|independentScopes，同键不同用户、操作、目标各自保存，纯键多命中返回 409|PASS|
|T06|hiddenListingAndConfirmedChat，实际 MySQL 下公开搜索无目标，详情拒绝，正常条目可读|PASS|
|T07|hiddenListingAndConfirmedChat、restrictedDuringQueueAndRenegotiation，旧会话、确认方案、排队接单及建单阻断|PASS|
|T08|hiddenListingAndConfirmedChat、scopedRetryAndRevocation，限制时重上架和下架被拒，重复同决定不重复通知，冲突与旧版本拒绝|PASS|
|T09|restrictedAfterPayment，已支付、待交接和原占用仍在|PASS|
|T10|restrictedAfterPayment，退款后订单取消，销售恢复在售，限制保留，详情仍被拒|PASS|
|T11|smoke 退货退款，原键同参返回原结果，换键 409，案卷快照及暂停时间相同，初审人回避，独立复核人确认|PASS|
|T12|审核通知增量恰为 1，collect 记录 1 条。phase11 查库核对操作及图片凭证，退款及放款重放沿用原编号|PASS|

HTTP 执行 scripts/smoke.mjs（PHASE9_REVIEW=1）、phase11.mjs、fixture.mjs 后运行 dispute-v03.mjs、catalog-test.mjs。均退出 0。DisputeRestartProbe 三组和 RestartProbe 一组强停 83 后新 JVM 核实退出 0。小程序原接口调用保持兼容。npm run check、build:mp-weixin、build:h5 均退出 0。微信开发者工具和 Android/iOS 真机本轮 WAIT。备份升级沿用 V0.3 证据，本轮另用空库迁移，未再次演练历史整库升级。

## 待协调与独立评审

- 按原接口 GET /request-result 仅携带本人身份和键，唯一命中返回已保存结果，多个作用域共用键返回 409，避免错取。客户端继续每笔新命令生成新键，响应丢失沿用原键并核查。公共平台需确认多命中时携带原操作和目标的查询契约。V0.3 历史行缺少作用域，仅原入口且原始摘要完全匹配才可复查权限回放。旧键单独查询或复用到其他目标时保守返回 409，待平台决定历史转换。旧键不应清库。
- 交易侧保留已有操作号去重，结果待核实时回查订单及资金进度。异常中断时外部命令可能只有请求登记，空响应不可据以断定资金失败。独立评审核对同键并发、原号恢复、旧回执和取消事务提交后续办。
- 公共平台确认审核人权限和本人回避、版本、限制原因、限制解除及历史决定查询。B 的 demo 仅能识别当前可见状态和有效版本。平台把限制与卖家下架合并存储时，必须提供独立的版本级限制资格。正式 restrict、投诉受理和复核回执、通知投递去重均 WAIT。投诉案件号需关联原异议请求、当前取消申请与复核记录。普通投诉不触发履约暂停。未接入其他成员的实现。
- 真机复验受限条目搜索、旧聊天建单拒绝、已付款订单履约、退货补证复核、断网后结果查询和切换角色。全平台权限撤销及通知服务故障待集成。评审前保留 V0.3 原有工作树修改。

## 回查兼容与证据范围

legacyReplayAndConflict 构造旧版回执，核对原参数回放、参数冲突和历史查询。V0.3 的离线私有记录未导入新测试库。演示账号的文件上传和登录、渠道回调及故障注入使用原控制方式，交易写命令范围见上表。对同一系统业务使用者权限复查取决于 Common 提供的实时授权结果。

## 运行摘录

以下摘自本次本地执行记录。各编号均为隔离演示数据。

```text
complete
线上 1426480654681718 已完成
线下 7658079651254446 已完成
未付取消 已取消
未交付退款 已取消
复核权限、退货证据与双方案件进度通过
退货退款 已取消
dispute-final
受理 异议处理中 2027-01-05T11:28:49.069623
受理 异议处理中 2027-01-05T11:28:49.069623
继续履约 待确认收货 2027-01-05T11:28:49.537157
继续履约 待确认收货 2027-01-05T11:28:49.537157
money-final
2027-01-05T11:28:41.152171 2027-01-05T11:28:41.152171 259200	1
refund 1	1	1	1 已取消	在售	已支付	collect:SUCCESS,refund:SUCCESS
2027-01-05T11:28:45.550771 2027-01-05T11:28:45.550771 259200	1
return 1	1	1	1 已取消	在售	已支付	collect:SUCCESS,refund:SUCCESS
catalog-final
PASS: test record logically removed
v031
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.406 s -- in campus.trade.QueuePolicyTest
[INFO] Tests run: 100, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 21.84 s -- in campus.trade.TradeTest
[INFO] Tests run: 103, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
final-before-verify
verified 36da8ecd-9d85-4ab5-b537-02bc337602e4 one complaint 6565757504287143 JVM 61200
final-lost-verify
verified 658cb0be-a458-485b-90b1-c0f743b107df one complaint 3910257381335816 JVM 52684
final-failure-verify
verified ef59266d-ff0c-4a3a-ae87-75803717ffd1 one complaint 3827962829277006 JVM 44336
final-funds-verify
verified generated pid=27876
verified committed pid=27876
verified voiding pid=27876
```
