-- MySQL 8 / H2 MySQL mode. Replace gift_account and gift_session with the shared identity adapter on integration.
CREATE TABLE IF NOT EXISTS gift_account (
  id BIGINT PRIMARY KEY, nickname VARCHAR(48) NOT NULL,
  eligible BOOLEAN NOT NULL, moderator BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE IF NOT EXISTS gift_session (
  token_hash CHAR(64) PRIMARY KEY, user_id BIGINT NOT NULL,
  expires_at DATETIME NOT NULL, FOREIGN KEY(user_id) REFERENCES gift_account(id)
);
CREATE TABLE IF NOT EXISTS gift_request (
  actor BIGINT NOT NULL, op VARCHAR(100) NOT NULL, request_key VARCHAR(80) NOT NULL,
  fingerprint CHAR(64) NOT NULL, result TEXT NOT NULL, PRIMARY KEY(actor, op, request_key)
);
CREATE TABLE IF NOT EXISTS item (
  item_id BIGINT AUTO_INCREMENT PRIMARY KEY, seller_id BIGINT NOT NULL,
  name VARCHAR(80) NOT NULL, category VARCHAR(32) NOT NULL, description VARCHAR(1000) NOT NULL,
  images TEXT NOT NULL, content_version INT NOT NULL DEFAULT 1,
  visibility_status VARCHAR(24) NOT NULL DEFAULT '待审核', publish_time DATETIME(3), deleted_at DATETIME(3),
  FOREIGN KEY(seller_id) REFERENCES gift_account(id)
);
CREATE TABLE IF NOT EXISTS gift_listing (
  listing_id BIGINT AUTO_INCREMENT PRIMARY KEY, item_id BIGINT NOT NULL UNIQUE,
  condition_level VARCHAR(24) NOT NULL, gift_status VARCHAR(24) NOT NULL DEFAULT '未开放',
  FOREIGN KEY(item_id) REFERENCES item(item_id)
);
CREATE TABLE IF NOT EXISTS claim_application (
  application_id BIGINT AUTO_INCREMENT PRIMARY KEY, listing_id BIGINT NOT NULL,
  applicant_id BIGINT NOT NULL, reason VARCHAR(500), submit_time DATETIME(3) NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT '待处理', UNIQUE(listing_id, applicant_id),
  INDEX gift_queue(listing_id,status,submit_time,application_id),
  FOREIGN KEY(listing_id) REFERENCES gift_listing(listing_id),
  FOREIGN KEY(applicant_id) REFERENCES gift_account(id)
);
CREATE TABLE IF NOT EXISTS gift_handover (
  handover_id BIGINT AUTO_INCREMENT PRIMARY KEY, application_id BIGINT NOT NULL UNIQUE,
  conversation_id BIGINT UNIQUE, arrangement_mode VARCHAR(24) NOT NULL DEFAULT '自行约定',
  appointment_status VARCHAR(24) NOT NULL DEFAULT '未预约', plan_version INT NOT NULL DEFAULT 0,
  appointment_end_reason VARCHAR(100),
  proposer_id BIGINT, meeting_time DATETIME, meeting_place VARCHAR(120),
  status VARCHAR(24) NOT NULL DEFAULT '待交接', cancel_reason VARCHAR(500), finish_time DATETIME(3),
  FOREIGN KEY(application_id) REFERENCES claim_application(application_id)
);
CREATE TABLE IF NOT EXISTS gift_notice (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, recipient BIGINT NOT NULL, listing_id BIGINT NOT NULL,
  body VARCHAR(250) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE TABLE IF NOT EXISTS gift_audit (
  item_id BIGINT NOT NULL, content_version INT NOT NULL, reviewer BIGINT NOT NULL,
  decision VARCHAR(24) NOT NULL, reason VARCHAR(500), PRIMARY KEY(item_id,content_version)
);
CREATE TABLE IF NOT EXISTS gift_file (
  ref VARCHAR(64) PRIMARY KEY, owner_id BIGINT NOT NULL, purpose VARCHAR(16) NOT NULL,
  payload MEDIUMBLOB NOT NULL, FOREIGN KEY(owner_id) REFERENCES gift_account(id)
);
CREATE TABLE IF NOT EXISTS gift_conversation (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, handover_id BIGINT NOT NULL UNIQUE,
  FOREIGN KEY(handover_id) REFERENCES gift_handover(handover_id)
);
CREATE TABLE IF NOT EXISTS gift_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, conversation_id BIGINT NOT NULL, sender_id BIGINT NOT NULL,
  body VARCHAR(500) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY(conversation_id) REFERENCES gift_conversation(id)
);
CREATE TABLE IF NOT EXISTS gift_complaint (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, handover_id BIGINT NOT NULL, submitter_id BIGINT NOT NULL,
  reason VARCHAR(80) NOT NULL, description VARCHAR(1000) NOT NULL, evidence TEXT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY(handover_id) REFERENCES gift_handover(handover_id)
);

CREATE TABLE IF NOT EXISTS gift_review_task (
  item_id BIGINT NOT NULL, content_version INT NOT NULL, content_snapshot TEXT NOT NULL,
  submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), reviewed_at DATETIME(3),
  PRIMARY KEY(item_id,content_version), FOREIGN KEY(item_id) REFERENCES item(item_id)
);
CREATE TABLE IF NOT EXISTS gift_restriction (
  item_id BIGINT NOT NULL, content_version INT NOT NULL, operator_id BIGINT NOT NULL,
  reason VARCHAR(500) NOT NULL, restricted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(item_id,content_version), FOREIGN KEY(item_id) REFERENCES item(item_id)
);
CREATE TABLE IF NOT EXISTS gift_evidence (
  ref VARCHAR(64) PRIMARY KEY, handover_id BIGINT NOT NULL,
  FOREIGN KEY(ref) REFERENCES gift_file(ref),
  FOREIGN KEY(handover_id) REFERENCES gift_handover(handover_id)
);
