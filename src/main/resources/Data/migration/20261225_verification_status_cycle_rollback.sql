-- ===================================
-- 验证记录表结构调整回滚
-- ===================================

ALTER TABLE `verification_record`
  DROP INDEX `idx_verification_status`,
  DROP COLUMN `verify_cycle`,
  DROP COLUMN `verification_status`;
