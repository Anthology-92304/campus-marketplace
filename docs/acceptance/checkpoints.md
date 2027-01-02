# V0.3 · 详细设计 4.2.8 逐项回归

按原四组表逐行统计 8 + 13 + 4 + 6 = 31 项。下表列出本次运行的测试方法。21 项达到本地断言范围，10 项有部分证据。正式渠道及跨组集成另验。旧版第 21～30 项对应新版第 22～31 项。旧版记录原样附后。

|号|旧号|前置|事件|预期与核对数据|实现|本次通过方法|范围与限制|
|---|---|---|---|---|---|---|---|
|1|1|确认 805 已建单|重复建单|仍返回订单 901，链接与锁定只生成一次。|TradeService|doubleOrder|本地断言通过|
|2|2|原单未关闭|到账晚于截止时间|按超期关闭，独立退款，不改新交易。|Funds|late|本地断言通过|
|3|3|已同意退货|只上传退货图片|仍取消处理中，不发出退款请求。|Cancellation|returns|本地断言通过|
|4|4|放款已完成|重放成功回调|只完成一次，标记售出，其他有效意向已关闭。|Funds|payoutReplayed / delivery|部分验证，放款重放和售出关闭意向分开断言|
|5|5|队首仍在协商|咨询者尝试建单|可咨询，不能绕过队首成交。|ConversationService|queue|本地断言通过|
|6|6|线下已交付|凭证保存失败|仅允许补存，自动确收前不开放取消和售后。|Fulfillment|deniedProofAndAccess|部分验证，拒绝非法引用、H5 断网重选及同表单回查已验证，未注入真机文件传输中途故障|
|7|7|取消待答复|到账后对方拒绝|到账时仍待确认，未交付且拒绝后回待交接。|Cancellation|paymentDuringReply / unresolvedBeforeDeadline|本地断言通过|
|8|8|同一订单再次申请|重用旧退货确认|不得退款，保留本笔占用。|Disputes|reviewDifferentAdministratorAndRequest|本地断言通过|
|9|9|未付款取消已生效|迟到实扣后重放通知|原单和付款记录均已取消，只登记一次独立退款。|Funds|refundAfterCancelled|本地断言通过|
|10|10|支付失败或超时已关单|分别注入真实扣款|保留已关闭和原付款终态，每笔实扣只退一次。|Funds|lateBankAfterTerminal|部分验证，关闭后注入成功流水，超时与明确失败的所有外部返回排列未枚举|
|11|11|订单已完成|重放原成功通知|不重建、不退款、不修改商品。不同流水须先核实。|Funds|replayAfterPaid|本地断言通过|
|12|12|两个买家均有有效确认，商品在售|同时发起建单|仅一笔锁定或占用成功，另一笔无生效订单和可用链接。|TradeService|doubleOrder|本地断言通过|
|13|13|线上待确认收货，期限届满|主动与自动同时确收|只有一个放款号，保留先取得资格的方式，完成一次。|Fulfillment|autoAndManual|本地断言通过|
|14|14|验货期内买家提出异议|并发登记放款或建案失败|异议先登记则暂停，放款先登记则拒绝异议。建案失败仍暂停，重试只关联一个案件。|Disputes / Fulfillment / DisputeRequests|registerAgainstReceipt / receiptOrAcceptanceFirst / pendingWithoutCase / automaticFirstAndRegistrationFirst|本地断言通过|
|15|15|渠道已成功|写资金结果后、业务更新前中断|事务回滚。按原编号恢复业务，一次划款。另测已有成功记录缺应用标记时可续办。|Funds|resumeAfterLocalRollback / settlementRollback|部分验证，本地回滚及按原编号重放，未用进程强停覆盖这个位置|
|16|16|建单事务已提交|响应丢失后恢复发链任务|按原确认号读回交易和生效链接。核对锁主和付款记录，未作废、未重复发链。|TradeService|sameMessageLostResult|本地断言通过。原发链进程证据见历史记录。|
|17|17|取消已同意，支付未明|确认期内实付|订单仍取消处理中，商品交易中，按交付事实核对退款资格。|Funds|acceptedBeforeCallback / twoCancelOutcomes|本地断言通过|
|18|18|正常退款已成功|重放退款成功通知|执行成功仅写一次，付款仍已支付，不再次恢复在售。|Funds|repeatedRefundAndStaleFailure|本地断言通过|
|19|19|新订单已取得锁定|旧单迟到实扣退款|只写旧单资金记录，新锁主、付款记录及期限不变。|Funds|refundAfterNewLink / late|本地断言通过|
|20|20|资金操作已成功|迟到失败通知|收款、放款、退款分别重放。成功不被降级，未完成的本地更新可继续。|Funds|repeatedRefundAndStaleFailure / replayAfterPaid / expiryAndCallback|本地断言通过|
|21|新增|双方同意取消，尚未退款|最终核实商品未退回|保留同意记录和占用，执行已终止，订单恢复异议处理中，不退款、不提前恢复计时。|Disputes / Cancellation|finalNotReturned|本地断言通过|
|22|21|双方均可申请取消|同一时刻各发一次申请|仅一个未结 requestId，另一请求返回冲突。重试不覆盖历史。|Cancellation|bothCancel|本地断言通过|
|23|22|同一原收款尚未划转|放款与退款同时申请|最多一项满足资格并提交指令，另一项被拒绝。未明结果不放开互斥。|Fulfillment|receiptReleaseGuards / releaseAgainstRefund|部分验证，验证已登记时阻止另一指令及答复竞争，未强制两个合法渠道指令同时注册|
|24|23|已到期且存在在途付款|超时任务和回调并发|查明前不释放。原期内到账且未关单按成功处理，若已超时关单则实扣独立退款。|Funds|expiryAndCallback / expiryWithUnresolved / reverseCloseOrdering|部分验证，实际并发及先核查后回调，未强制所有锁顺序|
|25|24|一件在售商品|两次提交、两个卖家端并发接单|同一买家只保留一条有效意向。排队模式仅队首被接受，后位仍待处理。|IntentService|simultaneousQueue|本地断言通过|
|26|25|发链成功，订单尚未提交|模拟建单锁定失败，执行作废|回滚建单并使原链接失效。买家不能查看或付款。原尝试已作废，无本次订单、付款记录和商品锁。|TradeService|recovery / staleVoid|本地断言通过|
|27|26|已提交作废意图|作废超时或回写前中断，重启后重放|查原号并幂等续办。仅作废目标链接，并发已生效链接不受影响。尝试号、发链号和引用不变，只有一次失效结果。|TradeService|recovery / concurrentVoidAndResume|部分验证，本轮仅回归作废与续办逻辑。发链重启证据沿用 Phase 8，未在作废成功与记账间强停。|
|28|27|非终态订单已付，原流水 A|通知另一流水 B，先未明，再证实实扣并重放|未明先查，核实后只退 B 一次。原款 A 仍可正常履约或取消。比对 A 的状态及到账时间、验货期限、订单状态、占用和 B 的退款号。|Funds|extraVerified|部分验证，注入未明和成功流水，未测试真实渠道核账|
|29|28|B 的独立退款已成功|重复发送退款成功回调|返回首次结果，不重复退款，不执行普通取消。B 只有一笔退款，应用标记已写。A、原申请和商品均不变。|Funds|extraVerified|部分验证，直接重放独立退款结果，未走公网通知|
|30|29|取消被拒，原支付仍未查明|尝试新付款及新取消，再核实未付且未到期|先拒绝两项请求并保留锁。查明后恢复待付款，可用原链接。核对已拒绝、取消处理中、原锁主及截止时间。无新指令和申请。|Cancellation|unknownRejected / haltBeforeDebitAfterRejection|本地断言通过|
|31|30|原付款在途，取消待答复，尚未交付|同意或拒绝与期内到账回调并发，交换提交顺序|答复先提交或回调先提交均只转占用一次。同意继续退款核验，拒绝恢复待交接。核对申请归属、已支付、占用交易号和订单。不得重复退款、反向加锁或释放其他锁。|Cancellation|twoCancelOutcomes / paymentDuringReply|部分验证，覆盖两种串行次序与实际竞争，未穷举交错时序|

---

# 详细设计 4.2.8 · Phase 11 冻结核对

30 项均已映射，20 项达到本地断言范围，10 项仍部分验证。最后一列逐条匹配本轮 Surefire 成功方法，未将方法通过等同于全部场景完成。进程证据沿用 Phase 8。历史记录见前一列。

|号|前置|事件|预期与数据检查|代码|测试|实测判定|Phase 9 回归证据|冻结回归|
|---|---|---|---|---|---|---|---|---|
|1|确认 805 已建单|重复建单|仍返回订单 901，链接与锁定只生成一次。|TradeService|doubleOrder|本地断言通过|列示 JUnit 方法通过，HTTP 同确认消息复用链接|JUnit 通过，HTTP 重复建单通过|
|2|原单未关闭|到账晚于截止时间|按超期关闭，独立退款，不改新交易。|Funds|late|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|3|已同意退货|只上传退货图片|仍取消处理中，不发出退款请求。|Cancellation|returns|本地断言通过|列示 JUnit 方法通过，双管理员复核和本次申请凭证核对通过|JUnit 通过，复核权限联调通过|
|4|放款已完成|重放成功回调|只完成一次，标记售出，其他有效意向已关闭。|Funds|payoutReplayed / delivery|部分验证，放款重放和售出关闭意向分开断言|列示 JUnit 方法通过|JUnit 通过|
|5|队首仍在协商|咨询者尝试建单|可咨询，不能绕过队首成交。|ConversationService|queue|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|6|线下已交付|凭证保存失败|仅允许补存，自动确收前不开放取消和售后。|Fulfillment|deniedProofAndAccess|部分验证，拒绝非法引用、H5 断网重选及同表单回查已验证，未注入真机文件传输中途故障|列示 JUnit 方法通过，phase9InvalidProof、phase9HandoverRetry、H5 离线及提交后丢响应重试通过，手机断网待测|JUnit 通过，H5 丢响应及断网回查通过|
|7|取消待答复|到账后对方拒绝|到账时仍待确认，未交付且拒绝后回待交接。|Cancellation|paymentDuringReply / unresolvedBeforeDeadline|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|8|同一订单再次申请|重用旧退货确认|不得退款，保留本笔占用。|Disputes|reviewDifferentAdministratorAndRequest|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|9|未付款取消已生效|迟到实扣后重放通知|原单和付款记录均已取消，只登记一次独立退款。|Funds|refundAfterCancelled|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|10|支付失败或超时已关单|分别注入真实扣款|保留已关闭和原付款终态，每笔实扣只退一次。|Funds|lateBankAfterTerminal|部分验证，关闭后注入成功流水，超时与明确失败的所有外部返回排列未枚举|列示 JUnit 方法通过|JUnit 通过|
|11|订单已完成|重放原成功通知|不重建、不退款、不修改商品。不同流水须先核实。|Funds|replayAfterPaid|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|12|两个买家均有有效确认，商品在售|同时发起建单|仅一笔锁定或占用成功，另一笔无生效订单和可用链接。|TradeService|doubleOrder|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|13|线上待确认收货，期限届满|主动与自动同时确收|只有一个放款号，保留先取得资格的方式，完成一次。|Fulfillment|autoAndManual|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|14|异议在期内提交|受理和放款抢占同一订单|受理先成功则暂停，放款先登记则拒绝新受理。两者不可同时成功。|Disputes|receiptRace|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|15|渠道已成功|写资金结果后、业务更新前中断|事务回滚。按原编号恢复业务，一次划款。另测已有成功记录缺应用标记时可续办。|Funds|resumeAfterLocalRollback / settlementRollback|部分验证，本地回滚及按原编号重放，未用进程强停覆盖这个位置|列示 JUnit 方法通过|JUnit 通过|
|16|建单事务已提交|响应丢失后恢复发链任务|按原确认号读回交易和生效链接。核对锁主和付款记录，未作废、未重复发链。|TradeService|sameMessageLostResult / RestartProbe|本地断言通过|列示 JUnit 方法通过，进程强停沿用上轮|JUnit 通过；进程强停沿用历史|
|17|取消已同意，支付未明|确认期内实付|订单仍取消处理中，商品交易中，按交付事实核对退款资格。|Funds|acceptedBeforeCallback / twoCancelOutcomes|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|18|正常退款已成功|重放退款成功通知|执行成功仅写一次，付款仍已支付，不再次恢复在售。|Funds|repeatedRefundAndStaleFailure|本地断言通过|列示 JUnit 方法通过|JUnit 通过，HTTP 退款重放通过|
|19|新订单已取得锁定|旧单迟到实扣退款|只写旧单资金记录，新锁主、付款记录及期限不变。|Funds|refundAfterNewLink / late|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|20|资金操作已成功|迟到失败通知|收款、放款、退款分别重放。成功不被降级，未完成的本地更新可继续。|Funds|repeatedRefundAndStaleFailure / replayAfterPaid / expiryAndCallback|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|21|双方均可申请取消|同一时刻各发一次申请|仅一个未结 requestId，另一请求返回冲突。重试不覆盖历史。|Cancellation|bothCancel|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|22|同一原收款尚未划转|放款与退款同时申请|最多一项满足资格并提交指令，另一项被拒绝。未明结果不放开互斥。|Fulfillment|receiptReleaseGuards / releaseAgainstRefund|部分验证，验证已登记时阻止另一指令及答复竞争，未强制两个合法渠道指令同时注册|列示 JUnit 方法通过|JUnit 通过|
|23|已到期且存在在途付款|超时任务和回调并发|查明前不释放。原期内到账且未关单按成功处理，若已超时关单则实扣独立退款。|Funds|expiryAndCallback / expiryWithUnresolved / reverseCloseOrdering|部分验证，实际并发及先核查后回调，未强制所有锁顺序|列示 JUnit 方法通过|JUnit 通过|
|24|一件在售商品|两次提交、两个卖家端并发接单|同一买家只保留一条有效意向。排队模式仅队首被接受，后位仍待处理。|IntentService|simultaneousQueue|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|25|发链成功，订单尚未提交|模拟建单锁定失败，执行作废|回滚建单并使原链接失效。买家不能查看或付款。 原尝试已作废，无本次订单、付款记录和商品锁。|TradeService|recovery / staleVoid|本地断言通过|列示 JUnit 方法通过|JUnit 通过|
|26|已提交作废意图|作废超时或回写前中断，重启后重放|查原号并幂等续办。仅作废目标链接，并发已生效链接不受影响。 尝试号、发链号和引用不变，只有一次失效结果。|TradeService|recovery / concurrentVoidAndResume / RestartProbe|部分验证，作废未明后重启成功，未在渠道成功和本地记账间再次强停|列示 JUnit 方法通过，进程强停沿用上轮|JUnit 通过；进程强停沿用历史|
|27|非终态订单已付，原流水 A|通知另一流水 B，先未明，再证实实扣并重放|未明先查，核实后只退 B 一次。原款 A 仍可正常履约或取消。 比对 A 的状态及到账时间、验货期限、订单状态、占用和 B 的退款号。|Funds|extraVerified|部分验证，注入未明和成功流水，未测试真实渠道核账|列示 JUnit 方法通过|JUnit 通过|
|28|B 的独立退款已成功|重复发送退款成功回调|返回首次结果，不重复退款，不执行普通取消。 B 只有一笔退款，应用标记已写。A、原申请和商品均不变。|Funds|extraVerified|部分验证，直接重放独立退款结果，未走公网通知|列示 JUnit 方法通过|JUnit 通过|
|29|取消被拒，原支付仍未查明|尝试新付款及新取消，再核实未付且未到期|先拒绝两项请求并保留锁。查明后恢复待付款，可用原链接。 核对已拒绝、取消处理中、原锁主及截止时间。无新指令和申请。|Cancellation|unknownRejected / haltBeforeDebitAfterRejection|本地断言通过|列示 JUnit 方法通过，phase9NoPaymentWhileCancelling 通过|JUnit 通过|
|30|原付款在途，取消待答复，尚未交付|同意或拒绝与期内到账回调并发，交换提交顺序|答复先提交或回调先提交均只转占用一次。同意继续退款核验，拒绝恢复待交接。 核对申请归属、已支付、占用交易号和订单。不得重复退款、反向加锁或释放其他锁。|Cancellation|twoCancelOutcomes / paymentDuringReply|部分验证，覆盖两种串行次序与实际竞争，未穷举交错时序|列示 JUnit 方法通过，模拟器取消中可查原付款|JUnit 通过|
