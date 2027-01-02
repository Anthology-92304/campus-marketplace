# 缺陷、证据与处置

|优先级|实证与影响|处理、负责人及放行条件|
|---|---|---|
|P1 已修复|本轮首次开启复核的 smoke 第五条在第 180 行失败，登记响应 2027-01-02T18:16:39.081090，回读为 2027-01-02T18:16:39.08109。Java LocalDateTime.toString 以三位为组，订单 JSON 使用 ISO 小数表示。严格比较将同一时刻判为不同。|仅在 DisputeRequests.register 的 inspectionPausedAt 返回字段使用 ISO_LOCAL_DATE_TIME。TradeTest.originalRequestReplay 增加持久化时间 JSON 与历史结果一致性及尾零差异样本。保留原 smoke 严格断言及业务时钟。三轮复测通过。|
|P0 迁移阻断|远端 campus 使用 V2__local_adapters，demo 使用另一份 V2。V5 从 demo_complaint 补登记，仅 demo 执行。campus 旧库可能有已建案却无登记号的交易。受理和恢复依赖未决关联，历史待核实订单可能被扫描。|B 与 D 先停旧任务并备份，在副本对账。禁止直接启用过期扫描。比较 06 的两类历史行和资金冲突。没有更改已执行迁移。|
|P0 权限合入阻断|集成 Demo.user 在非 GET 时校验认证和功能权限。移入本地 GET /request-result 后，仅按成员关系和管理员判断可能让刚撤销 SELL、BUY 或 MESSAGE 的人读到旧结果。|B 在目标分支接入 A 的实时权限判断，重放和回查使用原业务操作。用真实会话先写、撤权再查与重试。涉及集成身份文件，待 A/B 确认。属于静态合入风险。|
|P1 集成阻断|Cases、MockChannel、demo_event 在 campus 仍为本地适配器。案件接口尚无正式去重、版本和业务回执验收记录。|D 与 B 按 05 核对。禁止把本地替身结果写入正式验收。|
|P1 兼容边界|只有原键的 GET 多作用域命中返回 409，旧回执仅能匹配原路径及原请求体。幂等令牌只有摘要，旧行无法无损反推目标。|A/B 协调查询扩展及旧回执保留期。恢复时沿用完整参数，界面提示人工核对。|
|P1 交付风险|V0.3.1 新建的 TradeReplay、DisputeRequests、迁移、探针等处于未跟踪状态，只对 tracked 文件导出 diff 会遗漏。|按文件清单核对工作树及复制后的目标测试，评审前确认 Git 文件选择。|

本轮实际写入的交易源码及测试仅为 backend/src/main/java/campus/trade/DisputeRequests.java 和 backend/src/test/java/campus/trade/TradeTest.java。其余新增材料限于本目录。集成分支文件差异来自线上固定版本，只作评审。正式渠道、认证及平台状态机由对应成员决定。
