# 远端基线和冲突预判

GitHub 连接器两轮读取分支头，结果相同。原生 git ls-remote 在当前网络连接超时，远程缓存仅含旧 B 和 main。通过 compare 的 base_commit 读取真实分支头，再以冻结 SHA 比较各 head，并直接查阅关键文件。结果为静态交叉核查，未在目标目录执行合并。正负均相对 Phase 11。

|远程分支|本次完整 SHA|领先/落后|共同祖先|对照文件数|
|---|---|---|---|---|
|feature/second-hand-trading|[620f490b132b0eba28ec7b16218221960ab2ebde](https://github.com/Anthology-92304/campus-marketplace/commit/620f490b132b0eba28ec7b16218221960ab2ebde)|+0/−0|620f490|0|
|feature/member-a-user|[6ca19cc697ce9f181c834485ebb1158a88c07129](https://github.com/Anthology-92304/campus-marketplace/commit/6ca19cc697ce9f181c834485ebb1158a88c07129)|+1/−4|d85cbfa|31|
|feature/member-c-gift|[b6df52d8126062699184b182c9bc68b4408fe891](https://github.com/Anthology-92304/campus-marketplace/commit/b6df52d8126062699184b182c9bc68b4408fe891)|+22/−4|d85cbfa|72|
|integration/weixin-user-trade-gift|[f7ee330031d953959c7ca98493c7240698ad5df4](https://github.com/Anthology-92304/campus-marketplace/commit/f7ee330031d953959c7ca98493c7240698ad5df4)|+26/−0|620f490|144|
|feature/member-d-recycle-platform|[ddd5fea0e5b5fda1075fd2f0f087530c27eb9877](https://github.com/Anthology-92304/campus-marketplace/commit/ddd5fea0e5b5fda1075fd2f0f087530c27eb9877)|+27/−0|620f490|167|

集成头已包含 A、C、冻结 B。A→集成领先 29/落后 0，C→集成领先 8/落后 0。D 比集成头多 1 笔，反向 0，差异中 trade-backend 为 0，涉及 user-miniapp、user-management 和 recycle-backend。D 的独立端口 8083，组内先定是否纳入。本次不把 D 头直接指定为集成头。

## 最小移植

- 以共同祖先下 backend 为旧路径，目标 trade-backend。Phase 11 中相同文件在 GitHub compare 多显示 renamed，正常删除新增统计不能说明业务重写。以下 changes=0 指固定远端对照没有行变化，仍需按基线内容核对。
- 目标保留 CampusIdentity、Demo.user、Common、Api 根路径、注销检查、工程与运行配置。远端 Demo 增 47 行变化，保留 /me 与 Bearer、文件鉴权、测试注入禁用。CancelApi.java 7 行差异涉及 campus 防护，在目标代码内手工带入交易答复快照和处理选项。Cases.java 差异涉及 demo 和 campus 生效范围，保留双 profile 后接 openOnce 和凭证保留。PaymentAdapter.java 同样有 profile 变化。检查 Market 开启异步以及 Recovery 仅单一调度入口。
- mini/src/pages/trade/index.vue 远程有 61 行变化，本地 +27/−6。手工带入暂停时刻、待建案、进度、确收隐藏和刷新。保留远端 VITE_CAMPUS、VITE_API_BASE、VITE_USER_API、401 对应令牌清理、统一身份和跳转。user-miniapp/scripts/assemble.mjs 构建时复制源页、素材并改写 /static/trade/ 及赠送路径，直接修改生成页会丢失。
- B 交易库单独 TRADE_DB_URL、TRADE_DB_USER、TRADE_DB_PASSWORD。连接参数由配置注入，服务监听回环，读已提交。独立 demo 是 migration V1、V4 加 demo V2、V3、V5。目标 campus 是 migration V1 加 campus V2__local_adapters，适配后另有 V4。统一登记编号，demo 和 campus 建库历史分开。目标 V2 中 demo_event、demo_file、demo_complaint、demo_channel 仍为联调替身。C 使用独立 schema.sql 和下划线字段。同名 item 禁止合库直连。A users.sql、D 回收初始化独立检查。
- 在授权后的数据库副本先做 Flyway info、validate。按 tradeId 对照旧待核实、已暂停、已关联取消、已有 release、线上及线下。停任务后用平台清单按原号补齐，已暂停保留首次暂停，未暂停待核实取双方认可的冻结时间。统计符合条件但无登记数、同号多案数、暂停与 release 重叠数，均为零后启用扫描。V5 筛选用于 demo 历史，正式库独立核对。失败回到副本快照并核对支付与投诉结果。
- campus 应在统一入口覆盖按原操作权限回读、越权、异步建案、案件查询和放款互斥。D 替身移除前验证事务中只读本地投影和证据引用。保留 integration/smoke.py，增量回归使用 scripts/smoke.mjs、phase11.mjs 及 dispute-v03.mjs 的交易断言。独立脚本的 demo/token 环节需换成真会话和已有夹具。

## 逐文件移植表

|本地|增量位置|目标建议|核对方式|
|---|---|---|---|
|backend/src/main/java/campus/trade/DisputeRequests.java|0.3.1 叠加 + 本轮|trade-backend/src/main/java/campus/trade/DisputeRequests.java|新增候选|
|backend/src/main/java/campus/trade/TradeReplay.java|0.3.1 新增|trade-backend/src/main/java/campus/trade/TradeReplay.java|新增候选|
|backend/src/main/resources/db/demo/V5__legacy_dispute.sql|0.3|trade-backend/src/main/resources/db/demo/V5__legacy_dispute.sql|本地辅助|
|backend/src/main/resources/db/migration/V4__trade_dispute_request.sql|0.3|trade-backend/src/main/resources/db/migration/V4__trade_dispute_request.sql|本地辅助|
|backend/src/test/java/campus/trade/DisputeRestartProbe.java|0.3|trade-backend/src/test/java/campus/trade/DisputeRestartProbe.java|本地辅助|
|scripts/dispute-v03.mjs|0.3|scripts/dispute-v03.mjs|本地辅助|
|backend/src/main/java/campus/trade/Api.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/Api.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/CancelApi.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/CancelApi.java|手工合入|
|backend/src/main/java/campus/trade/Cases.java|0.3|trade-backend/src/main/java/campus/trade/Cases.java|手工合入|
|backend/src/main/java/campus/trade/ChatApi.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/ChatApi.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Common.java|0.3|trade-backend/src/main/java/campus/trade/Common.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/ConversationService.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/ConversationService.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Db.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/Db.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Disputes.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/Disputes.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Fulfillment.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/Fulfillment.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Funds.java|0.3|trade-backend/src/main/java/campus/trade/Funds.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/ItemService.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/ItemService.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Market.java|0.3|trade-backend/src/main/java/campus/trade/Market.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/OrderApi.java|0.3.1 叠加|trade-backend/src/main/java/campus/trade/OrderApi.java|路径转换，核对原文|
|backend/src/main/java/campus/trade/Recovery.java|0.3|trade-backend/src/main/java/campus/trade/Recovery.java|路径转换，核对原文|
|backend/src/test/java/campus/trade/TradeTest.java|0.3.1 叠加 + 本轮|trade-backend/src/test/java/campus/trade/TradeTest.java|路径转换，核对原文|
|mini/src/pages/trade/index.vue|0.3|mini/src/pages/trade/index.vue|手工合入|
|scripts/phase11.mjs|0.3|scripts/phase11.mjs|本地辅助|
|scripts/smoke.mjs|0.3.1 叠加|scripts/smoke.mjs|本地辅助|
