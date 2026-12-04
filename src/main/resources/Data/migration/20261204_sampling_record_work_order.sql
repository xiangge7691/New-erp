-- ===================================
-- 取样记录·生产任务归属
-- 1) sampling_record 增加 work_order_id（取样所属批次工单）
-- 2) 按检验任务回填历史取样记录的工单
-- 3) 无检验任务的旧记录按「品种名称 + 批号」在工单唯一时回填
-- 说明：
--   1. 全部通过 information_schema 判断，幂等，可重复执行
--   2. 不指定 AFTER，新增列追加到表尾，避免大表因列位置调整触发表重建
--   3. 批号在不同品种间可重复，不能单独作为批次归属条件；
--      历史兜底匹配必须同时限定 object_name = work_order.preparation_name
-- 执行库：192.168.5.100/erp_db（测试）；生产库需人工确认后执行
-- ===================================

-- -----------------------------------
-- 1. 关联生产任务ID
-- -----------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sampling_record' AND COLUMN_NAME = 'work_order_id');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `sampling_record` ADD COLUMN `work_order_id` BIGINT DEFAULT NULL COMMENT ''关联生产任务ID（取样所属批次工单，手工取样未关联时为空）''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------
-- 2. 生产任务索引（按工单反查取样记录）
-- -----------------------------------
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sampling_record' AND INDEX_NAME = 'idx_sampling_work_order');
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `sampling_record` ADD INDEX `idx_sampling_work_order` (`work_order_id`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------
-- 3. 回填：通过检验任务取样步骤关联的工单（同一取样单被多条任务引用时取最小工单ID）
-- -----------------------------------
UPDATE `sampling_record` s
JOIN (
    SELECT sampling_ref_id, MIN(work_order_id) AS work_order_id
    FROM `inspection_task`
    WHERE sampling_ref_id IS NOT NULL
      AND is_deleted = 0
      AND work_order_id IS NOT NULL
    GROUP BY sampling_ref_id
) t ON t.sampling_ref_id = s.id
SET s.work_order_id = t.work_order_id
WHERE s.work_order_id IS NULL;

-- -----------------------------------
-- 4. 回填：无检验任务的手工取样单，同品种同批号仅对应一张工单时补齐
--    （同品种同批号存在多张工单属于数据异常，保持为空，由查询侧兜底）
-- -----------------------------------
UPDATE `sampling_record` s
JOIN (
    SELECT batch_number, preparation_name, MIN(work_order_id) AS work_order_id
    FROM `work_order`
    WHERE is_deleted = 0
      AND batch_number IS NOT NULL AND batch_number <> ''
      AND preparation_name IS NOT NULL AND preparation_name <> ''
    GROUP BY batch_number, preparation_name
    HAVING COUNT(*) = 1
) w ON w.batch_number = s.batch_no AND w.preparation_name = s.object_name
SET s.work_order_id = w.work_order_id
WHERE s.work_order_id IS NULL
  AND s.item_category IN ('中间产品', '成品');
