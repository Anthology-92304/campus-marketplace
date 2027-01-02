# 本轮变动

按先前源码包内相对路径和内容比较。另附 docs/acceptance 下的本轮说明、日志摘要、测试索引及实际界面截图。测试进程停机点保存在独立临时目录，评审包只保留日志结果。文件总表及摘要见 MANIFEST.tsv。

## 更新

- backend/src/main/java/campus/trade/CancelApi.java
- backend/src/main/java/campus/trade/Cases.java
- backend/src/main/java/campus/trade/ConversationService.java
- backend/src/main/java/campus/trade/Db.java
- backend/src/main/java/campus/trade/Disputes.java
- backend/src/main/java/campus/trade/Fulfillment.java
- backend/src/main/java/campus/trade/Funds.java
- backend/src/main/java/campus/trade/PaymentAdapter.java
- backend/src/main/java/campus/trade/TradeService.java
- backend/src/test/java/campus/trade/TradeTest.java
- docs/api.md
- docs/checks.md
- docs/matrix.md
- docs/trade.md
- mini/src/pages/trade/index.vue
- scripts/smoke.mjs

## 新增代码和脚本

- backend/src/test/java/campus/trade/RestartProbe.java
- scripts/acceptance-fixture.mjs
- scripts/link-check.mjs
- scripts/order-ui.cjs
- scripts/ui8.cjs
