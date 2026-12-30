-- ===================================
-- 退库单增加退料间字段
-- 日期：2026-12-30
-- 说明：return_order 增加 return_room 列，记录退料间（退料存放位置，文本）
-- 脚本可重复执行（按 information_schema 判断列是否存在）
-- ===================================

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'return_order' AND COLUMN_NAME = 'return_room'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `return_order` ADD COLUMN `return_room` VARCHAR(50) DEFAULT NULL COMMENT ''退料间（退料存放位置）'' AFTER `status`',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
