# Git 提交和推送建议 · 仅供确认

当前 feature/trade-spec-v0.3，本地基线 620f490b132b0eba28ec7b16218221960ab2ebde。暂存区为空。旧版评审包仅作只读对比。保留 feature/second-hand-trading 与本地增量工作树，人工确认前暂停。

1. 组长确认本轮目标 SHA 和 D 纳入顺序。操作前重新读同名远程分支，若有新提交再核对路径。先核对忽略项、令牌、文件摘要及 source/target 对照。
2. 确认后 B 在当前工作区按实际开发顺序选取文件及补丁块。用上轮评审包校对 V0.3 和 V0.3.1，混合文件建议按组件组织。每组查 staged diff，禁止按目录无差别暂存。真实提交时间，保留测试、V4、V5、探针及新类。
3. B 的独立评审线建议普通推送到 feature/trade-spec-v0.3。远程同名分支已有未知历史时停止。独立源码目录直接进入集成会重建 backend，需要组长另设基于已核实集成头的迁移分支，建议 feature/b-trade-integration-v031。
4. 迁移分支仅选取 06 的业务增量。A 复查认证与组装，C 核查物品及赠送边界，D 核查投诉、版本控制和迁移清单。联调测试在目标目录执行。分别记录两条线的 SHA、文件统计及验收范围。仅普通显式单分支推送，PR 及合入另行确认。
5. 在小组最后四天中，首日优先路径、权限及数据库，次日投诉与限制联测，第三日微信双端和故障回查，最后一天只复核阻断项与签字。

|顺序|建议提交摘要|选取范围|
|---|---|---|
|1|feat(trade): pause inspection at registration and recover case creation|V4、demo V5、登记、建案、撤销、凭证、恢复、放款互斥和权限依赖|
|2|fix(trade): reauthorize scoped replay and guard restricted listings and review|Db、TradeReplay、控制器、会话、展示、复核、首登时间返回值。与上一项有编译依赖的控制器放在同一批|
|3|fix(mini): reflect paused inspection before case assignment|源页局部改动，保留认证和组装逻辑|
|4|test(trade): retain recovery probes and replay assertions|TradeTest、重启探针和 HTTP 脚本，包括本轮时间精度断言|
|5|docs(trade): record V0.3.1 incremental review and group integration gates|原有文档增量、版本材料和本目录|

## 评审时工作树清单

共 44 个路径，含两轮业务增量与本轮交付文档。M 表示已修改，?? 表示未跟踪。

```text
 M README.md
 M backend/src/main/java/campus/trade/Api.java
 M backend/src/main/java/campus/trade/CancelApi.java
 M backend/src/main/java/campus/trade/Cases.java
 M backend/src/main/java/campus/trade/ChatApi.java
 M backend/src/main/java/campus/trade/Common.java
 M backend/src/main/java/campus/trade/ConversationService.java
 M backend/src/main/java/campus/trade/Db.java
 M backend/src/main/java/campus/trade/Disputes.java
 M backend/src/main/java/campus/trade/Fulfillment.java
 M backend/src/main/java/campus/trade/Funds.java
 M backend/src/main/java/campus/trade/ItemService.java
 M backend/src/main/java/campus/trade/Market.java
 M backend/src/main/java/campus/trade/OrderApi.java
 M backend/src/main/java/campus/trade/Recovery.java
 M backend/src/test/java/campus/trade/TradeTest.java
 M docs/acceptance/checkpoints.md
 M docs/acceptance/defects.md
 M docs/api.md
 M docs/files.md
 M docs/final.md
 M docs/matrix.md
 M docs/trade.md
 M mini/src/pages/trade/index.vue
 M scripts/phase11.mjs
 M scripts/smoke.mjs
?? backend/src/main/java/campus/trade/DisputeRequests.java
?? backend/src/main/java/campus/trade/TradeReplay.java
?? backend/src/main/resources/db/demo/V5__legacy_dispute.sql
?? backend/src/main/resources/db/migration/V4__trade_dispute_request.sql
?? backend/src/test/java/campus/trade/DisputeRestartProbe.java
?? docs/preintegration-v0.3.1/01-review.md
?? docs/preintegration-v0.3.1/02-defects.md
?? docs/preintegration-v0.3.1/03-regression.md
?? docs/preintegration-v0.3.1/04-weixin.md
?? docs/preintegration-v0.3.1/05-contracts.md
?? docs/preintegration-v0.3.1/06-conflicts.md
?? docs/preintegration-v0.3.1/07-git.md
?? docs/spec-v0.3-changes.md
?? docs/spec-v0.3-impact.md
?? docs/spec-v0.3-integration.md
?? docs/spec-v0.3-tests.md
?? docs/spec-v0.3.1-report.md
?? scripts/dispute-v03.mjs
```
