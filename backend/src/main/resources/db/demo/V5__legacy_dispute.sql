-- Only a demo installation owns these historical cases. Retain existing pauses.
INSERT INTO trade_dispute_request
(disputeRequestId,tradeId,inspectionPausedAt,progress,complaintId,application)
SELECT concat('legacy-',c.complaintId),t.tradeId,
       coalesce(t.inspectionPausedAt,now(6)),'已关联',c.complaintId,c.history->'$[0]'
FROM trade t JOIN demo_complaint c ON t.tradeId=c.tradeId
WHERE c.kind='履约异议' AND t.paymentMethod='线上'
AND (t.status IN ('异议处理中','取消处理中') OR
     (t.status='待确认收货' AND c.status='待核实'))
AND c.complaintId=(select max(x.complaintId) from demo_complaint x
                   where x.tradeId=t.tradeId and x.kind=c.kind)
AND c.status<>'继续履约'
AND NOT EXISTS (SELECT 1 FROM payment_operation p WHERE p.tradeId=t.tradeId AND p.action='release')
AND NOT EXISTS (SELECT 1 FROM trade_dispute_request r WHERE r.tradeId=t.tradeId);
UPDATE trade t JOIN trade_dispute_request r ON r.tradeId=t.tradeId
SET t.inspectionPausedAt=r.inspectionPausedAt,
    t.status=IF(t.status='待确认收货','异议处理中',t.status)
WHERE r.disputeRequestId LIKE 'legacy-%';
