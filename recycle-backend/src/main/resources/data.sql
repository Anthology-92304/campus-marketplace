-- Local service point 42 matches user-management's local point manager.
INSERT INTO recycle_category SELECT * FROM (VALUES
 (3,'书刊纸品','本','请保持干燥，去除塑封及金属夹。'),
 (5,'小型电器','件','请取出可拆卸电池，破损或漏液设备不予接收。'),
 (6,'旧衣织物','件','请清洗、晾干并分类装袋。')
) AS c(id,n,u,r) WHERE NOT EXISTS (SELECT 1 FROM recycle_category WHERE category_id=c.id);
INSERT INTO recycle_service_point(service_point_id,name,location,capacity)
 SELECT 42,'图书馆回收点','图书馆东侧回收亭',3 WHERE NOT EXISTS (SELECT 1 FROM recycle_service_point WHERE service_point_id=42);
INSERT INTO recycle_point_category SELECT 42,category_id FROM recycle_category c
 WHERE category_id IN (3,5,6) AND NOT EXISTS (SELECT 1 FROM recycle_point_category p WHERE p.category_id=c.category_id AND service_point_id=42);
