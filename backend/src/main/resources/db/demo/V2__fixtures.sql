CREATE TABLE demo_user(id BIGINT PRIMARY KEY,nickname VARCHAR(32),admin BOOLEAN);
INSERT INTO demo_user VALUES (101,'林晓',false),(102,'陈屿',false),(103,'方晴',false),(104,'周宁',false),(105,'审核员',true);
CREATE TABLE demo_event(id BIGINT AUTO_INCREMENT PRIMARY KEY,recipient BIGINT,event VARCHAR(50),ref BIGINT);
CREATE TABLE demo_file(ref VARCHAR(100) PRIMARY KEY,owner BIGINT,mime VARCHAR(64),bytes MEDIUMBLOB);
CREATE TABLE demo_complaint(complaintId BIGINT PRIMARY KEY,tradeId BIGINT,requestId BIGINT,kind VARCHAR(32),status VARCHAR(32),history JSON,INDEX(tradeId));
CREATE TABLE demo_channel(operationId VARCHAR(128) PRIMARY KEY,result JSON);