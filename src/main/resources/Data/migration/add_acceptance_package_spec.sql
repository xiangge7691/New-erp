-- ===================================
-- 货物验收"包装规格"字段 + 入库明细/标签打印用快照
-- 1) acceptance_detail 增加 package_spec（验收明细录入）
-- 2) stock_in_detail 增加 package_spec（验收整单入库时带入，供 PDA 入库标签打印）
-- 说明：
--   1. 全部通过 information_schema 判断，幂等，可重复执行
--   2. 不指定 AFTER，新增列追加到表尾，避免线上大表因列位置调整触发表重建
--   3. 存量数据为空（NULL），不影响既有记录
-- ===================================

-- -----------------------------------
-- 1. acceptance_detail 增加包装规格
-- -----------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'acceptance_detail' AND COLUMN_NAME = 'package_spec');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `acceptance_detail` ADD COLUMN `package_spec` VARCHAR(100) DEFAULT NULL COMMENT ''包装规格''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------
-- 2. stock_in_detail 增加包装规格（验收带入，标签打印用）
-- -----------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_in_detail' AND COLUMN_NAME = 'package_spec');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `stock_in_detail` ADD COLUMN `package_spec` VARCHAR(100) DEFAULT NULL COMMENT ''包装规格（验收明细带入，PDA标签打印用）''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
