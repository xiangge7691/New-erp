-- ===================================
-- 验证记录表结构调整（验证管理按原型改造）
-- 说明：
--   1) 新增 verification_status 验证状态（计划/完成/取消），默认"计划"；
--   2) 新增 verify_cycle 验证周期（月），下次验证日期在状态为"完成"时按
--      执行日期 + 验证周期(月)自动推算，可手动修改并落库；
--   3) 到期提醒改为按 验证状态='计划' 的执行日期判断，下次验证日期不触发首页待办；
--   4) 保留 next_verify_date 列（手动修改的下次验证日期需要保存）；
--   5) reminder_status 不再使用但暂不删除，避免旧版本后端仍在查询该列时报错，
--      待新版本稳定后再单独执行 DROP COLUMN `reminder_status`。
-- 仅需执行一次
-- ===================================

ALTER TABLE `verification_record`
  ADD COLUMN `verification_status` VARCHAR(20) NOT NULL DEFAULT '计划'
      COMMENT '验证状态（计划/完成/取消）' AFTER `related_object`,
  ADD COLUMN `verify_cycle` INT DEFAULT NULL
      COMMENT '验证周期（月）' AFTER `execute_date`,
  ADD INDEX `idx_verification_status` (`verification_status`);
