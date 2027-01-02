# V0.3 · 本地运行

仅在隔离库运行。配置 TRADE_DB_URL、TRADE_DB_USER、TRADE_DB_PASSWORD 后在 backend 运行 Maven clean package。使用 demo profile 启动 jar。DEMO_API 与 mini 的 VITE_API_BASE 指向相同的 /api/v1。运行 node scripts/smoke.mjs，再以 node scripts/fixture.mjs 输出的“异议”订单号运行 node scripts/dispute-v03.mjs 订单号。默认扫描间隔 15 秒，trade.jobs=false 时没有定时补偿。迁移边界见 spec-v0.3-changes.md。

---

# 成员 B · 二手交易本地联调

基线 d85cbfa，分支 feature/second-hand-trading。原仓库只有 README 和忽略规则，未提供构建、迁移、登录及其他组员的运行代码。按四份规约和成员 B 原型，后端采用 Spring Boot 3.5.16、Java 17 目标字节码、Spring JDBC 和 MySQL 8，Flyway 管理迁移。小程序沿用 uni-app、Vue 3、TypeScript、原型样式和素材。演示入口仅绑定本机。没有真实交易。

下方阶段数字为历史基线。当前结果见 [冻结报告](final.md)。测试前清除旧环境配置。专项回归使用 trade_final_http 替代下文 trade_demo。

## 启动

使用 JDK 17 或兼容版本、Maven 3.9、Node 24、MySQL 8.4。先在本机创建两个专用的空库 trade_test 和 trade_demo，字符集 utf8mb4。为本机开发账号授予这两个库的 DDL、读写权限。不要指向已有团队库。以下 PowerShell 命令从仓库根目录执行。

```powershell
$env:TRADE_DB_USER = Read-Host 'MySQL 用户'
$env:TRADE_DB_PASSWORD = [Net.NetworkCredential]::new('',(Read-Host 'MySQL 密码' -AsSecureString)).Password
$env:TRADE_DB_URL = 'jdbc:mysql://127.0.0.1:3306/trade_test?connectionTimeZone=Asia/Shanghai'
mvn -f backend/pom.xml clean package
# 确认构建成功后切换到独立演示库。测试会写入数据。
$env:TRADE_DB_URL = $env:TRADE_DB_URL.Replace('/trade_test','/trade_demo')
$env:SPRING_PROFILES_ACTIVE = 'demo'
Push-Location mini
npm.cmd ci
npm.cmd run check
npm.cmd run build:mp-weixin
npm.cmd run build:h5
Pop-Location
$env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS=([System.Uri]::new((Resolve-Path ./mini/dist/build/h5).Path)).AbsoluteUri+'/'
java -jar backend/target/trade-0.1.0.jar
```

在另一终端执行 `node scripts/smoke.mjs`，将写入五组独立订单及样例图片。浏览器打开 http://127.0.0.1:8080 。微信开发者工具导入 mini/dist/build/mp-weixin，原型使用 touristappid；本地模拟器需允许本机调试请求。服务地址可在编译前设置 VITE_API_BASE（含 /api/v1）。没有配置正式 AppID、域名或真机网络。停止后端后再重新打包，避免 Windows 锁住 JAR。

选择演示身份，卖家发布，审核员审核，再切换买家直接咨询或提交意向。排队接单由卖家先接队首。卖家在我的会话提出方案，买家确认，线上由卖家生成链接，买家在订单详情付款。线下由买家确认方案后建单。凭证使用真实图片引用。使用订单详情刷新进度。平台处理使用 [接口](api.md) 中的演示管理员入口。所有演示账户都可在本机切换，不能作为正式认证。重启后需重新登录。

## 开发进度与集成边界

|阶段|交付与验证|
|---|---|
|0|核对需求 5.2、分析 2.3、概要 2.3～2.7、详设 4.2、二手原型。原型自身 19 项用例仅作为基线，不计入新代码测试。|
|1|backend/src/main/resources/db/migration/V1__trade.sql 和 db/demo 下 V2、V3。空库迁移、测试用户和复核员初始化已执行。|
|2|商品发布、审核、编辑、搜索、撤架、重上架、逻辑删除。MySQL 测试及 HTTP 发布查询。|
|3|有效队列、消息、确认、咨询。队首优先、并发提交接单和 HTTP 游标已验证。|
|4|发链、建单、锁定、收款、独立退款。真实行锁竞争、渠道模拟失败及回写中断测试。|
|5|线下与线上交接、放款、验货。双路径 HTTP 实测，自动确收由数据库期限夹具触发。|
|6|取消、声明、异议、退货。测试包含拒绝后付款未明、异议和放款竞争、复核人限制及旧申请隔离。|
|7|本机演示版构建、HTTP 和部分浏览器交互已查。正式公共模块及微信实机验收未完成。|

后端路径为 backend/src/main/java/campus/trade。Api、ChatApi、OrderApi、CancelApi 分组处理请求。Db 用 JdbcTemplate 做映射，Row 是内部及接口投影，Market.java 中的枚举和记录表达状态及标识。未按每表单列 Mapper 接口和完整强类型 DTO。事务从销售行开始，按需锁定会话、意向、订单、支付、取消、案件和资金记录。仅保存答复的事务先提交，执行阶段重新加锁。技术字段位于消息 content.linkAttempts、trade_cancellation.processContext、payment_operation.context 和生成列 businessKeyHash。模拟渠道使用独立账本。Recovery 每 15 秒扫描未完操作和截止时间，外部请求在事务外发出。

**合入前** 需由公共模块提供 Common、Cases 对应实现及授权、图片访问、审核和通知适配，协调 item、conversation、conversation_message 表归属和用户外键。模拟审核和投诉数据与正式系统隔离。demo 的登录、文件和渠道接口不得直接对外开放。非 demo 配置缺少正式适配器时不能单独启动。没有引入其他子系统功能。没有推送、合并或部署。

## 本地验证记录

2026-12-27，Windows、JDK 25、MySQL 8.4.11、Node 24。Maven clean package 成功。QueuePolicyTest 3 项、TradeTest 30 项，失败、错误、跳过均为 0。使用临时独立 MySQL 和两个线程的竞争测试；支付用 MockChannel。详见 [30 个检查点](checks.md) 和 [追踪矩阵](matrix.md)。项目测试没有清空其他表；另建新库可重做首次运行。


## 最终回归

[测试总结](acceptance/summary.md) · [逐项验收](acceptance/checkpoints.md) · [用例追踪](acceptance/trace.md) · [缺陷记录](acceptance/defects.md) · [测试方法](acceptance/tests.md)

Phase 8 执行基线 33 项，当时 Java 回归 79 项。五条 HTTP 流程在独立演示库复跑。演示时仅开放本机。付款恢复的渠道明确未扣款标记为 NOT_DEBITED，必须具有渠道侧原号禁止再扣能力。结果未明时保持原占用。仅按测试用途执行 scripts 下的脚本，会在当前 demo 库写入业务样例。

以下保留 Phase 8 操作记录，旧脚本依赖当时界面。冻结版请使用文末命令。需另装 Playwright 与 Edge 并设置 NODE_PATH 及 SHOTS。验收库建议每次使用全新空库。微信端实测须按测试总结中的环境要求进行。
```powershell
node scripts/smoke.mjs
node scripts/ui8.cjs
node scripts/acceptance-fixture.mjs
node scripts/order-ui.cjs
node scripts/link-check.mjs
```

## 冻结版专项回归

只用于空白专用演示库。确保 mysql 在 PATH 中并连接同一后端使用的本机库。库名格式为 trade_名称_http。先加载上述账号环境变量。脚本每次生成新样本。

    $env:DEMO_API='http://127.0.0.1:8080/api/v1'
    $env:DEMO_ROOT='http://127.0.0.1:8080/'
    $env:DEMO_DB='trade_final_http'
    $env:MYSQL_PORT='3306'
    $env:PHASE9_REVIEW='1'
    node scripts/smoke.mjs
    node scripts/fixture.mjs
    $env:MYSQL_PWD=$env:TRADE_DB_PASSWORD
    try {
      node scripts/phase11.mjs
      node scripts/catalog-test.mjs
    } finally { Remove-Item Env:MYSQL_PWD }

catalog-test 预期独占新库、仅有上述脚本的样本，会逻辑删除自己创建的测试杯。浏览器专项需另备 Playwright（通过 NODE_PATH 引用）、Chromium 或指定 EDGE_BIN，并将 SHOTS 指向本地截图目录。H5 编译地址须与 DEMO_API 相同。执行 node scripts/link-check.mjs，另执行 node scripts/phase11-ui.cjs 加上 fixture 输出的线下待交接编号。设置 DROP_LOOKUP=1 可同时中断首次回查，需换一笔未交接订单。旧版 phase9-ui、ui8、order-ui 仅供历史复现。

真机编译前在 mini 下配置 VITE_API_BASE 为受限转发地址（含 /api/v1）再运行 npm run build:mp-weixin。仅对受信测试设备开放，勿共享项目私有配置。使用自己的测试 AppID。交付包不含个人局域网转发脚本。
