# V0.3 回归记录

隔离 MySQL 8.4，端口 34103。测试、HTTP、重启、升级和无 demo 迁移分库。冻结版 83/83，适配版 Maven clean package 95/95，0 失败、0 错误、0 跳过。QueuePolicyTest 3，TradeTest 92。保留原方法，调整旧暂停断言和异步取案步骤，新增 12 个方法。T 编号为场景，不能与方法数相加。

|编号|已验证的行为|证据|
|---|---|---|
|T01|核验成功立即暂停|pauseBeforeAcceptance、H5|
|T02|到期、线下及非法输入不登记|invalidDeadlineAndOffline、emptyProof|
|T03|未建案和未受理时阻止确收|pendingWithoutCase、pauseBeforeAcceptance|
|T04|服务失败保留暂停及重试任务|DisputeRestartProbe failure|
|T05|新 JVM 原号恢复|failure → verify|
|T06|同键原号、重复不再暂停|originalRequestReplay、dispute-v03.mjs|
|T07|主动确收竞争及两种次序|registerAgainstReceipt、receiptOrAcceptanceFirst|
|T08|到期扫描与登记互斥|registrationAndExpiredTaskContend、automaticFirstAndRegistrationFirst|
|T09|已有放款操作拒绝登记，原号不变|automaticFirstAndRegistrationFirst|
|T10|重复受理保留首次时刻|pausedAcrossReviewAndConfirmation|
|T11|继续履约只顺延一次|pauseBeforeAcceptance、dispute.log|
|T12|另有未决不得恢复|anotherUnresolvedRequestBlocksResume|
|T13|同意保留、执行终止、不退款、占用不变|finalNotReturned|
|T14|案件创建后响应丢失原号找回|lost → verify|
|T15|登记回滚无暂停、无案件|registrationRollback|
|T16|提交后调用前强停恢复|before → verify|
|T17|V3 待核实及已受理订单补登记|post.log、db.log|
|T18|交付核查不触发验货暂停|deliveryCheckIsIndependent|

单测用独立库构造到期时间及额外未决历史行，未改验收数据。重启探针使用测试类路径和同一隔离库，禁定时任务，测试发布器截住即时派发。分别运行 campus.trade.DisputeRestartProbe 的 before、lost、failure 加独立标记文件，退出码 83 后以 verify 和对应文件启动新 JVM，显式执行恢复和重复派发。每组仅一个案件，暂停时间不变，无放款。故障用替身注入，未对正式服务断电。

## 端到端

- smoke.mjs 五条通过，线上、线下完成，未付款取消、未交付退款、退货退款均已取消。phase11.mjs 回查资金、图片权限、重复交接 259200 秒。catalog-test.mjs 发布、审核、改类和筛选通过。
- dispute-v03.mjs 订单 3316245794564551 两次同键登记、两次受理、两次恢复。原截止 17:04:53.649585，新截止 17:05:32.123740，同为 1 月 4 日，顺延 38.474155 秒。微信开发者工具自动化分别进入同一订单，截图 wx-before、wx-paused、wx-resumed。写操作由 HTTP 驱动。暂停时无确认收货，恢复后重新出现。模拟器未自动点通图片预览，未在微信端全程操作管理员。
- TypeScript、mp-weixin、H5 构建成功。Edge H5 实际提交异议、暂停显示在 2.3 秒内不递减，确认入口隐藏。另验 GET 失败重试、断网上传重选、写回包和首次查询丢失后回查、凭证预览。未重复提交。
- 检查表 31 项，局部覆盖的 10 项为 4、6、10、15、23、24、27、28、29、31。历史结果及缺口见 acceptance/checkpoints.md。证据目录仅含筛选过的日志及本次截图。

## 真机复测

1. 用受限局域网 demo 中继地址配置 VITE_API_BASE 后重新编译，导入 mini/dist/build/mp-weixin。勿用模拟器的回环地址。手机与电脑同网，扫码真机调试。
2. 买家打开新线上待确认订单，记录剩余时间，点提出异议，填说明、上传新证据、确认。检查立即暂停、隐藏确收，切后台后返回仍不减少。待建案时应提示已登记，无需重提。
3. 卖家检查证据与补证权限，管理员受理后核对买家剩余时间不变。决定继续履约后刷新，倒计时从原剩余时间继续。切换网络核对图片可预览、错误消失、无重复单。
4. 换单测试协商取消、提交退货、暂未证实和另一管理员复核。最终未退回应保留占用和暂停，继续履约才恢复。另验正常确收后不能再次提出履约异议。记录设备、时间、订单及截图。
