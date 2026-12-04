-- ===================================
-- 取样记录·生产任务归属 回滚
-- 说明：删除索引与 work_order_id 字段；回填的数据随字段一并丢弃
-- ===================================

SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sampling_record' AND INDEX_NAME = 'idx_sampling_work_order');
SET @ddl := IF(@idx_exists > 0,
    'ALTER TABLE `sampling_record` DROP INDEX `idx_sampling_work_order`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sampling_record' AND COLUMN_NAME = 'work_order_id');
SET @ddl := IF(@col_exists > 0,
    'ALTER TABLE `sampling_record` DROP COLUMN `work_order_id`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
