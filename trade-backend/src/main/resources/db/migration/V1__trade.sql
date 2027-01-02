CREATE TABLE item (
  `itemId` BIGINT PRIMARY KEY,
  `sellerId` BIGINT NOT NULL,
  `name` VARCHAR(120) NOT NULL,
  `category` VARCHAR(64) NOT NULL,
  `description` TEXT NOT NULL,
  `images` JSON NOT NULL,
  `publishTime` DATETIME(6),
  `contentVersion` INT NOT NULL,
  `visibilityStatus` VARCHAR(24) NOT NULL,
  `deletedAt` DATETIME(6),
  approvedVersion INT,INDEX(visibilityStatus,deletedAt,publishTime),INDEX(sellerId)
) ENGINE=InnoDB;
CREATE TABLE sale_listing (
  `listingId` BIGINT PRIMARY KEY,
  `itemId` BIGINT NOT NULL,
  `listedPrice` DECIMAL(12,2) NOT NULL,
  `condition` VARCHAR(160) NOT NULL,
  `acceptanceMode` VARCHAR(20) NOT NULL,
  `saleStatus` VARCHAR(20) NOT NULL,
  `lockedByTradeId` BIGINT,
  `activeTradeId` BIGINT,
  UNIQUE(itemId),UNIQUE(lockedByTradeId),UNIQUE(activeTradeId),CHECK ((saleStatus='在售' OR saleStatus='已售出') AND lockedByTradeId IS NULL AND activeTradeId IS NULL OR saleStatus='已锁定' AND lockedByTradeId IS NOT NULL AND activeTradeId IS NULL OR saleStatus='交易中' AND activeTradeId IS NOT NULL AND lockedByTradeId IS NULL)
) ENGINE=InnoDB;
CREATE TABLE purchase_intent (
  `intentId` BIGINT PRIMARY KEY,
  `listingId` BIGINT NOT NULL,
  `buyerId` BIGINT NOT NULL,
  `sellerId` BIGINT NOT NULL,
  `conversationId` BIGINT,
  `intendedPrice` DECIMAL(12,2),
  `handoverTime` DATETIME(6),
  `handoverLocation` VARCHAR(160),
  `inquiryContent` TEXT,
  `submitTime` DATETIME(6) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `rejectReason` VARCHAR(255),
  INDEX(listingId,submitTime,intentId),activeBuyer BIGINT GENERATED ALWAYS AS (IF(status IN ('待处理','协商中'),buyerId,NULL)) STORED,UNIQUE(listingId,activeBuyer)
) ENGINE=InnoDB;
CREATE TABLE conversation (
  `conversationId` BIGINT PRIMARY KEY,
  `itemId` BIGINT NOT NULL,
  `buyerId` BIGINT NOT NULL,
  `sellerId` BIGINT NOT NULL,
  `conversationType` VARCHAR(24) NOT NULL,
  `createTime` DATETIME(6) NOT NULL,
  `lastMessageTime` DATETIME(6),
  `status` VARCHAR(16) NOT NULL,
  UNIQUE(itemId,buyerId,sellerId,conversationType)
) ENGINE=InnoDB;
CREATE TABLE trade (
  `tradeId` BIGINT PRIMARY KEY,
  `listingId` BIGINT NOT NULL,
  `buyerId` BIGINT NOT NULL,
  `sellerId` BIGINT NOT NULL,
  `intentId` BIGINT,
  `conversationId` BIGINT NOT NULL,
  `confirmedMessageId` BIGINT NOT NULL,
  `itemSnapshot` JSON NOT NULL,
  `transactionPrice` DECIMAL(12,2) NOT NULL,
  `paymentMethod` VARCHAR(16) NOT NULL,
  `handoverArrangement` JSON NOT NULL,
  `actualHandoverTime` DATETIME(6),
  `actualHandoverLocation` VARCHAR(160),
  `handoverNote` TEXT,
  `handoverImages` JSON,
  `returnTime` DATETIME(6),
  `returnImages` JSON,
  `returnConfirmTime` DATETIME(6),
  `firstHandoverSubmitTime` DATETIME(6),
  `inspectionDeadline` DATETIME(6),
  `inspectionPausedAt` DATETIME(6),
  `receiptConfirmTime` DATETIME(6),
  `receiptConfirmMode` VARCHAR(24),
  `cancellationApplicant` VARCHAR(16),
  `cancellationReason` TEXT,
  `cancellationStatus` VARCHAR(16),
  `createTime` DATETIME(6) NOT NULL,
  `status` VARCHAR(24) NOT NULL,
  UNIQUE(confirmedMessageId),INDEX(buyerId,status,createTime),INDEX(sellerId,status,createTime),INDEX(status,inspectionDeadline)
) ENGINE=InnoDB;
CREATE TABLE pending_payment (
  `pendingPaymentId` BIGINT PRIMARY KEY,
  `tradeId` BIGINT NOT NULL,
  `paymentLink` VARCHAR(512) NOT NULL,
  `paymentAmount` DECIMAL(12,2) NOT NULL,
  `createTime` DATETIME(6) NOT NULL,
  `expireTime` DATETIME(6) NOT NULL,
  `paymentStatus` VARCHAR(20) NOT NULL,
  `paidTime` DATETIME(6),
  UNIQUE(tradeId),UNIQUE(paymentLink),INDEX(paymentStatus,expireTime)
) ENGINE=InnoDB;
CREATE TABLE conversation_message (
  `messageId` BIGINT PRIMARY KEY,
  `conversationId` BIGINT NOT NULL,
  `senderId` BIGINT NOT NULL,
  `messageType` VARCHAR(24) NOT NULL,
  `content` JSON NOT NULL,
  `replyToMessageId` BIGINT,
  `sendTime` DATETIME(6) NOT NULL,
  `readTime` DATETIME(6),
  INDEX(conversationId,messageId)
) ENGINE=InnoDB;
CREATE TABLE trade_cancellation (
  `requestId` BIGINT PRIMARY KEY,
  `tradeId` BIGINT NOT NULL,
  `applicant` JSON NOT NULL,
  `reason` TEXT NOT NULL,
  `submitTime` DATETIME(6) NOT NULL,
  `responder` JSON,
  `responseTime` DATETIME(6),
  `confirmationStatus` VARCHAR(20) NOT NULL,
  `executionStatus` VARCHAR(20) NOT NULL,
  `applicantHandoverStatus` VARCHAR(20) NOT NULL,
  `responderHandoverStatus` VARCHAR(20),
  processContext JSON,INDEX(tradeId,requestId)
) ENGINE=InnoDB;
CREATE TABLE payment_operation (
  `operationId` VARCHAR(64) PRIMARY KEY,
  `tradeId` BIGINT NOT NULL,
  `action` VARCHAR(24) NOT NULL,
  `amount` DECIMAL(12,2) NOT NULL,
  `currency` VARCHAR(3) NOT NULL,
  `result` VARCHAR(24) NOT NULL,
  `providerRef` VARCHAR(128),
  `requestTime` DATETIME(6) NOT NULL,
  `resultTime` DATETIME(6),
  `mock` BOOLEAN NOT NULL,
  context JSON,businessKeyHash CHAR(64) GENERATED ALWAYS AS (SHA2(JSON_UNQUOTE(JSON_EXTRACT(context,'$.businessKey')),256)) STORED,UNIQUE KEY uk_payment_op_key(businessKeyHash),INDEX(tradeId,action)
) ENGINE=InnoDB;
ALTER TABLE sale_listing ADD FOREIGN KEY (itemId) REFERENCES item(itemId);
ALTER TABLE sale_listing ADD FOREIGN KEY (lockedByTradeId) REFERENCES trade(tradeId);
ALTER TABLE sale_listing ADD FOREIGN KEY (activeTradeId) REFERENCES trade(tradeId);
ALTER TABLE purchase_intent ADD FOREIGN KEY (listingId) REFERENCES sale_listing(listingId);
ALTER TABLE purchase_intent ADD FOREIGN KEY (conversationId) REFERENCES conversation(conversationId);
ALTER TABLE conversation ADD FOREIGN KEY (itemId) REFERENCES item(itemId);
ALTER TABLE trade ADD FOREIGN KEY (listingId) REFERENCES sale_listing(listingId);
ALTER TABLE trade ADD FOREIGN KEY (intentId) REFERENCES purchase_intent(intentId);
ALTER TABLE trade ADD FOREIGN KEY (conversationId) REFERENCES conversation(conversationId);
ALTER TABLE trade ADD FOREIGN KEY (confirmedMessageId) REFERENCES conversation_message(messageId);
ALTER TABLE pending_payment ADD FOREIGN KEY (tradeId) REFERENCES trade(tradeId);
ALTER TABLE conversation_message ADD FOREIGN KEY (conversationId) REFERENCES conversation(conversationId);
ALTER TABLE conversation_message ADD FOREIGN KEY (replyToMessageId) REFERENCES conversation_message(messageId);
ALTER TABLE trade_cancellation ADD FOREIGN KEY (tradeId) REFERENCES trade(tradeId);
ALTER TABLE payment_operation ADD FOREIGN KEY (tradeId) REFERENCES trade(tradeId);
CREATE TABLE request_replay(actor BIGINT,token VARCHAR(128),fingerprint CHAR(64) NOT NULL,response JSON,PRIMARY KEY(actor,token));
