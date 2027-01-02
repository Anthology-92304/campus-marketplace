# V0.3 · 本地交付范围

95 项 JUnit、5 条 HTTP、3 对 JVM 及微信模拟器订单页已验证。31 项核对见 acceptance/checkpoints.md。微信真机、正式公共服务及平台级非功能要求待验收。详见 spec-v0.3-tests.md。以下为 Phase 11 历史。

---

# 成员 B · Phase 11 冻结交付

## 结论

成员 B 独立演示与用户真机验收完成。实际资金、正式公共服务及全组联合部署未验收。冻结范围为本地 feature/second-hand-trading 工作树，基准 d85cbfa263e2ca9f057ee3fb3bd62df006fd2999。初始提交只有 README 与忽略规则，无法从 Git 还原每轮中间版本。阶段记录与本轮结果分开保存。

## 最终回归

在独立 MySQL 8.4 实例新建测试、联调、默认配置核查三个空库。JDK 25、目标 Java 17、Maven 3.9.9、Node 24，复用本机依赖。证据路径相对评审包 evidence/final。

|范围|结果|证据|
|---|---|---|
|Maven 离线 clean package|83 项通过，含队列 3 项、TradeTest 80 项，失败、错误、跳过均为 0。JDK 动态加载测试代理有警告|maven.txt、junit.tsv|
|前端|类型检查、微信及 H5 构建退出码均为 0，单独的回归构建使用本机地址，已验收真机目录未替换|results.txt、check.txt、mp-weixin.txt、h5.txt|
|HTTP|线上、线下均完成，未付款取消、未交付退款、退货退款均已取消。含复核权限|smoke.txt|
|数据核查|重复交接两次对照均为 259200 秒，重复付款、确收受限，检查独立收款、放款、退款笔数，未授权读凭证返回 401 或 403|phase11.txt|
|商品|样本与图片字节核对，分类与关键词组合，编辑后第二版审核及测试记录逻辑删除|catalog-test.txt|
|H5|模拟 GET 中断、上传中断、服务端已保存但丢响应且首次核查失败，重连回查无二次提交。专属链接权限及失效通过。旧脚本首次查找已改名按钮超时，更新显示文案定位后重跑，保留待交接及链接失效断言|browser.txt、link.txt|
|隔离|未启用 demo 时空库无演示表，缺正式 Common 实现而停止启动。符合当前独立模块边界|profile.txt|

[30 项核对](acceptance/checkpoints.md) 已逐行匹配成功方法，20 项本地断言达到表列范围，4、6、10、15、22、23、26、27、28、30 为部分验证。未把模拟渠道当作真实支付。进程中断沿用 Phase 8 的 killfinal.log、startfinal.log，未在冻结阶段重做强停。并发与事务方法包括 doubleOrder、simultaneousQueue、autoAndManual、receiptRace、expiryAndCallback、twoCancelOutcomes、refundAfterNewLink、resumeAfterLocalRollback。没有穷举所有锁顺序。

## 阶段记录

|阶段|实施及证据|
|---|---|
|0～1|核对四份规约与原型，建立工程、Flyway、枚举及适配器。逐阶段入口见 [运行说明](trade.md)|
|2～3|商品审核与检索、购买意向、有效队列、会话与确认消息|
|4～5|专属链接、24 小时限期、支付恢复、交接、72 小时验货和模拟放款|
|6～7|协商取消、异议、退回核查、退款及第一轮 33 项基线|
|8|专项复现、事务竞争、重启续办和 79 项回归，见 [缺陷明细](acceptance/defects.md) 与 [旧测试总结](acceptance/summary.md)|
|9|小程序付款、会话跳转、管理员处理和交接输入，增至 83 项，见 [复测记录](phase9.md)|
|10|会话、详情卡片、角色操作和服务端期限倒计时，见 [界面记录](phase10.md)|
|11|鉴权取图、组件尺寸、断网回查、意向卡片和样本修正，见 [记录](phase11.md)。用户确认图片、重连、重复提交、会话、倒计时复测完成，最后核对水杯、分类及其他商品图文通过。该结论来自用户，包内截图为开发者工具及浏览器记录。|

## 小组集成清单与风险

|边界|当前契约与交接事项|
|---|---|
|公共身份和资料|Common.user、admin、profile 对接正式身份与角色。Demo 允许本地切换身份，不能对公网开放。审核接口须与负责同学统一角色和内容版本授权。|
|图片、通知、审核|Common.files、notify、audit 接入正式实现，统一私有文件授权、审核结果与通知去重。前端登录、图片上传下载和案件查询仍引用 demo 路径，正式版须切换。|
|案件|Cases.current、open、append 对接投诉模块，保留订单、申请、案件及复核人归属。模拟管理入口、回调与场景注入受 demo 限制。|
|支付|PaymentAdapter 生成及作废链接、收款、放款、退款、查询和 excludeUnsent。正式接入另需验签、授权和原号防重，未接入真实渠道。|
|数据|V1 创建公共及交易表，V2、V3 仅演示。先对齐 item、conversation、conversation_message、request_replay 与公共表负责人及迁移版本，禁止直接套用到共享库。|
|代码合并|核对 Spring 扫描范围、Clock、异常处理、/api/v1 路由、mini 的 App.vue、main.ts、pages.json、manifest.json、依赖锁、静态资源和根 README、.gitignore。未获取远端最新成员分支，冲突仅为预判。|

## 提交建议

按 [逐文件清单](files.md) 复核，分别准备后端与迁移、前端、测试脚本、交付文档四组变更。演示截图和测试报告随评审包交付。历史脚本、历史记录中的端口只适用于当时环境。未进行暂存、提交、推送、合并或部署。
