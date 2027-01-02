CREATE TABLE trade_dispute_request (
  disputeRequestId VARCHAR(64) PRIMARY KEY,
  tradeId BIGINT NOT NULL,
  inspectionPausedAt DATETIME(6) NOT NULL,
  progress VARCHAR(20) NOT NULL,
  complaintId BIGINT NULL UNIQUE,
  unresolved BOOLEAN NOT NULL DEFAULT TRUE,
  application JSON NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  retryAt DATETIME(6) NULL,
  INDEX byTrade(tradeId, unresolved),
  INDEX due(progress, retryAt),
  FOREIGN KEY (tradeId) REFERENCES trade(tradeId)
);
