CREATE TABLE IF NOT EXISTS recycle_category (
 category_id BIGINT PRIMARY KEY, name VARCHAR(40) NOT NULL, unit VARCHAR(10) NOT NULL, requirements VARCHAR(300) NOT NULL
);
CREATE TABLE IF NOT EXISTS recycle_service_point (
 service_point_id BIGINT PRIMARY KEY, name VARCHAR(80) NOT NULL, location VARCHAR(120) NOT NULL,
 capacity INT NOT NULL CHECK(capacity >= 0), enabled BOOLEAN DEFAULT TRUE NOT NULL
);
CREATE TABLE IF NOT EXISTS recycle_point_category (
 service_point_id BIGINT REFERENCES recycle_service_point, category_id BIGINT REFERENCES recycle_category,
 PRIMARY KEY(service_point_id,category_id)
);
CREATE TABLE IF NOT EXISTS recycle_application (
 application_id BIGINT AUTO_INCREMENT PRIMARY KEY, applicant_id BIGINT NOT NULL, handler_id BIGINT,
 service_point_id BIGINT NOT NULL, category_id BIGINT NOT NULL, item_name VARCHAR(80) NOT NULL,
 quantity INT NOT NULL CHECK(quantity>0), description VARCHAR(500) NOT NULL,
 preferred_date DATE NOT NULL, preferred_slot INT NOT NULL, status VARCHAR(20) NOT NULL,
 submit_time TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP, confirm_time TIMESTAMP WITH TIME ZONE,
 FOREIGN KEY (service_point_id,category_id) REFERENCES recycle_point_category
);
CREATE INDEX IF NOT EXISTS idx_mine ON recycle_application(applicant_id, application_id);
CREATE INDEX IF NOT EXISTS idx_tasks ON recycle_application(service_point_id,status,application_id);
CREATE TABLE IF NOT EXISTS recycle_appointment (
 appointment_id BIGINT AUTO_INCREMENT PRIMARY KEY, application_id BIGINT NOT NULL REFERENCES recycle_application,
 operator_id BIGINT NOT NULL, scheduled_date DATE NOT NULL, slot_id INT NOT NULL, location VARCHAR(120) NOT NULL,
 status VARCHAR(16) NOT NULL, change_reason VARCHAR(255),
 active_application BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('有效','已履约') THEN application_id END),
 UNIQUE(active_application)
);
CREATE TABLE IF NOT EXISTS recycle_handling_record (
 record_id BIGINT AUTO_INCREMENT PRIMARY KEY, application_id BIGINT NOT NULL REFERENCES recycle_application,
 operator_id BIGINT NOT NULL, record_type VARCHAR(16) NOT NULL, record_time TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
 note VARCHAR(500), actual_category_id BIGINT REFERENCES recycle_category, actual_quantity INT, actual_unit VARCHAR(10),
 actual_handover_time TIMESTAMP WITH TIME ZONE,
 CHECK(record_type NOT IN ('拒绝','异常') OR (note IS NOT NULL AND LENGTH(TRIM(note))>0))
);
CREATE INDEX IF NOT EXISTS idx_records ON recycle_handling_record(application_id,record_id);
-- A retry and its successful result commit in the same transaction.
CREATE TABLE IF NOT EXISTS recycle_request (
 user_id BIGINT, operation VARCHAR(120), request_key VARCHAR(128), payload VARCHAR(4000) NOT NULL,
 result VARCHAR(4000), PRIMARY KEY(user_id,operation,request_key)
);
