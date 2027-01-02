ALTER TABLE gift_handover ADD COLUMN IF NOT EXISTS appointment_end_reason VARCHAR(100);
UPDATE gift_handover SET appointment_status='已取消', appointment_end_reason='已交付'
WHERE status='已完成' AND appointment_status='待确认';
