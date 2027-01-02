# V0.3 · 变更与回归问题

V03-01 登记前置属于规约变化。V03-02 并发或重放时建案回写影响零行触发单行更新异常，已改为仅对未关联行做条件更新，允许已关联时无操作。originalRequestReplay 和进程恢复验证通过。图 2-24 旧文字见差异表，未修改规约。

---

# 问题复现与修复记录

P1 影响资金、资格或流程闭环，P2 影响输入或反馈。复现日志为 evidence/before.log、confirmed.log、more.log 等摘录。最终回归报告见 evidence 下的 TradeTest 和 package8.log。各测试先在本地隔离库造单。码表 Fault 表示操作被服务层拒绝。

|编号|级别 / 文件|复现及实际|预期与根因|局部处理|回归|
|---|---|---|---|---|---|
|D01|P1 Funds / PaymentAdapter|只登记收款，申请取消，运行执行器，出现渠道成功|待答复禁止新付款。恢复调用把未发指令当作可重新发送|先查询，演示渠道按原编号原子封住未发操作。UNKNOWN 继续核查|unsentCancel、closedWithActivePayment 通过|
|D02|P1 Funds / Cancellation / CancelApi|拒绝后渠道确认未扣，订单仍不能正常恢复|明确未扣且未到期应恢复待付款。原逻辑只识别一般失败和成功|区分查明未扣、失败、在途三类结果。仅明确未扣的旧指令退出当前指令选择，重付沿用原链接和锁主|unresolvedThenAbsent、retryUnpaid、unknownRejected 通过|
|D03|P1 Disputes|有首交接记录却可认定从未交付|互斥事实缺少校验，存在跳过退货的路径|核对首次提交与已存凭证并要求记录处理意见|contradictoryConclusion、reviewDifferentAdministratorAndRequest 通过|
|D04|P1 TradeService|带作废标记再次续办，JSON 重写影响行数为 0，作废停滞|已登记意图仍须使用原编号作废。原补偿依赖更新行数或旧快照|锁定确认消息后核对正式订单和当前尝试编号，复用原渠道结果，允许重复补偿|staleVoid、concurrentVoidAndResume、RestartProbe 通过|
|D05|P1 Fulfillment / Funds|测试移除商品占用，再确收，资金表已登记放款|操作登记前未校验实际占用和有效收款|登记前核对支付、当前商品归属和互斥指令，补偿发送前重新核对占用与申请|ownershipBeforeRelease、settlementRollback、payoutReplayed 通过|
|D06|P1 Disputes / Cases|空证据提交被接受。同一上传引用可再用于不同交易的异议|只校验非空列表中的引用和文件所有者|初次申请必填说明及证据，demo 用附件锁与案件历史核查跨案件引用。既有正例及 smoke 增加有效证据和管理员记录|emptyProof、screenshotNotReusable、ownerAndWindow、退货 HTTP 通过|
|D07|P1 ConversationService|确认后、关单前的消息被用作后续购买意愿|仅比较确认时间，未绑定关单交易|记录关联原单编号并比对处理结果时间或原超时点|staleRenew、beforeAndAfterPlan 通过。首轮夹具引用不存在的关闭时间列，改用原截止时间后复现|
|D08|P2 mini/src/pages/trade/index.vue|退款终态仍提示验货暂停。交付声明空值只返回通用报错|终态沿用历史计时字段，表单未区分缺失项|限制计时显示，补充声明、取消原因和异议图文提示|ui8、order-ui 浏览器断言通过|
|D09|P2 Db.Row.sub|探针核验 JSON 子对象时将 Map.toString 当成 JSON，解析失败|已解析对象应保留原 JSON 结构|支持对象和 JSON 字符串两种投影。目录测试对卖家投影直接读取 Row|两个 JVM 完成恢复验证，catalogueRights 通过|

新增测试沿用原有禁止条件。既有正例的异议说明和凭证改为有效输入。增加渠道明确未扣的模拟返回，原先期望未发指令查询为空的断言同步检查渠道拒发结果。只在独立 demo 适配器使用本库账本。一次手动启动误指向本轮测试库，历史注入的 UNKNOWN 操作与互斥夹具触发续办告警。最终联调用空库 b8local，测试库与评审资料分离。测试夹具故障、浏览器定位等待失败和端口占用按验证过程问题记录。
