-- ===================================
-- 退库单状态流转（草稿/已完成/已取消）
-- 日期：2026-12-30
-- 说明：
--   1) return_order 增加 status 列：草稿（不回增库存）/ 已完成（已回增库存）/ 已取消（已回滚库存）
--   2) 历史退库单创建时已直接回增库存，列新增后统一回填为「已完成」
--   3) return_order_detail 增加 stock_id 列，记录确认退库时实际回增的库存批次，取消时据此精确回滚
-- 脚本可重复执行（按 information_schema 判断列/索引是否存在）
-- ===================================

-- 1. return_order.status：退库单状态
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND COLUMN_NAME = 'status'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `return_order` ADD COLUMN `status` VARCHAR(20) NOT NULL DEFAULT ''草稿'' COMMENT ''退库单状态：草稿/已完成/已取消'' AFTER `remark`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 历史退库单（列首次新增时库内已有记录）创建时已回增库存，回填为已完成
SET @sql := IF(@col_exists = 0,
    'UPDATE `return_order` SET `status` = ''已完成''',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. return_order.status 普通索引（按状态筛选退库单）
SET @idx_exists := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND INDEX_NAME = 'idx_return_order_status'
);
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `return_order` ADD INDEX `idx_return_order_status` (`status`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. return_order_detail.stock_id：确认退库时实际回增的库存批次ID（取消回滚定位用）
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order_detail' AND COLUMN_NAME = 'stock_id'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `return_order_detail` ADD COLUMN `stock_id` BIGINT DEFAULT NULL COMMENT ''确认退库时回增的库存批次ID（取消回滚定位）'' AFTER `out_detail_id`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
