# 回归执行记录

仓库根目录执行。测试时间取本机日志。MySQL 8.4.11 仅 127.0.0.1:34139，本轮新建独立实例，trade_pre_test 用于 Maven，trade_pre_http 用于 HTTP，后端 127.0.0.1:18239。demo、模拟支付、关闭定时扫描。业务请求由脚本真实调用，本轮不使用正式资金。日志为执行摘录，保留旧版证据在原位置。

|检查|实际结果|证据范围|
|---|---|---|
|修复前 mvn -o package|103/103|初始脚本第五条的尾零问题由 HTTP 暴露|
|修复后 mvn -o package|103/103，0 失败、错误及跳过，构建成功|新增 originalRequestReplay 断言，原 103 项保留|
|PHASE9_REVIEW=1 node scripts/smoke.mjs|初次 4 条完成，第五条失败。修复后 3 轮各 5 条全部通过|含旧键、同意后重放、退货凭证、审核角色隔离、重复复核和证据不变|
|node scripts/phase11.mjs|修复前后退出 0|三组实际 HTTP 和数据库记录，图片归属、重复写入、付款放款退款|
|fixture.mjs + dispute-v03.mjs|修复前后退出 0|登记、关联、重复受理及恢复，冻结点与恢复期限核对|
|catalog-test.mjs|修复前后退出 0|公开检索、图片、修改、重新审核与逻辑删除|
|恢复、迁移|沿用 V0.3 和 V0.3.1 历史证据|见 ../spec-v0.3-tests.md、../spec-v0.3.1-report.md。历史重启、旧库升级、开发工具和 H5 场景分别保留原范围|
|前端|沿用 V0.3.1 类型、H5 及 mp-weixin 编译证据|本轮未动前端。台账中的 Phase 11 真机只覆盖原版，目标 campus 微信工具与真机 WAIT|

详设 4.2.8 原有 31 项映射沿用 ../acceptance/checkpoints.md 的新版部分。历史的部分覆盖继续保留。四人库、网络故障、权限矩阵、渠道及业务回执均需联调验证。

## 现场摘录

```text
pre
[INFO] Tests run: 103, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
smoke
线上 6648955879974135 已完成
线下 3049132590458559 已完成
未付取消 已取消
未交付退款 已取消
首次失败记录（控制台摘录）
scripts/smoke.mjs:180:14
['2027-01-02T18:16:39.081090', '2027-01-02T18:16:39.08109']
post
[INFO] Tests run: 103, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
ok0
线上 103905359064356 已完成
线下 1623696761728014 已完成
未付取消 已取消
未交付退款 已取消
复核权限、退货证据与双方案件进度通过
退货退款 已取消
ok1
线上 2292424368565226 已完成
线下 709499125249944 已完成
未付取消 已取消
未交付退款 已取消
复核权限、退货证据与双方案件进度通过
退货退款 已取消
ok2
线上 7548681406293060 已完成
线下 8649897345867383 已完成
未付取消 已取消
未交付退款 已取消
复核权限、退货证据与双方案件进度通过
退货退款 已取消
ph2
4439376083481548 intent/trade/payment/cancel 1	1	1	0
8065187273672955 intent/trade/payment/cancel 1	1	1	0
refund 1	1	1	1 已取消	在售	已支付	collect:SUCCESS,refund:SUCCESS
3707983846061737 intent/trade/payment/cancel 1	1	1	0
return 1	1	1	1 已取消	在售	已支付	collect:SUCCESS,refund:SUCCESS
r2
受理 异议处理中 2027-01-05T18:22:15.792185
受理 异议处理中 2027-01-05T18:22:15.792185
继续履约 待确认收货 2027-01-05T18:22:16.211538
继续履约 待确认收货 2027-01-05T18:22:16.211538
cat2
PASS: test record logically removed
```
