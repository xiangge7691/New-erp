-- ===================================
-- 导航栏图标可编辑 + 生产任务与退库管理联动
-- 日期：2026-12-29
-- 说明：
--   1) permission 增加 icon 列，保存导航菜单图标（Iconify 图标名，如 ri:home-4-line）
--   2) return_order 增加 work_order_id / work_order_code 列，记录退库单关联的生产任务
-- 脚本可重复执行（按 information_schema 判断列是否存在）
-- ===================================

-- 1. permission.icon：菜单图标
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permission' AND COLUMN_NAME = 'icon'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `permission` ADD COLUMN `icon` VARCHAR(64) DEFAULT NULL COMMENT ''菜单图标（Iconify 图标名，如 ri:home-4-line）'' AFTER `display_order`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. return_order.work_order_id：关联生产任务ID
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND COLUMN_NAME = 'work_order_id'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `return_order` ADD COLUMN `work_order_id` BIGINT DEFAULT NULL COMMENT ''关联生产任务ID（work_order.work_order_id）'' AFTER `production_plan_no`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. return_order.work_order_code：关联生产任务编号
SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND COLUMN_NAME = 'work_order_code'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `return_order` ADD COLUMN `work_order_code` VARCHAR(50) DEFAULT NULL COMMENT ''关联生产任务编号（冗余，便于查询展示）'' AFTER `work_order_id`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. return_order.work_order_id 普通索引（按生产任务查询退库单）
SET @idx_exists := (
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND INDEX_NAME = 'idx_return_order_work_order'
);
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `return_order` ADD INDEX `idx_return_order_work_order` (`work_order_id`)',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
