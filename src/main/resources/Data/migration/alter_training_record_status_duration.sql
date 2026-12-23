-- ===================================
-- 培训记录表结构调整
-- 说明：
--   1) 新增 training_status 培训状态（计划/完成/取消），默认"计划"；
--   2) training_duration 改为 DECIMAL(4,1)，支持 0.5 小时精度；
--   3) 下次培训到期日改为按 training_date + training_cycle 动态计算，
--      删除冗余列 next_training_date；
--   4) 提醒改为按培训状态排除"取消"，删除 reminder_status 列；
-- 仅需执行一次
-- ===================================

ALTER TABLE `training_record`
  ADD COLUMN `training_status` VARCHAR(20) NOT NULL DEFAULT '计划'
      COMMENT '培训状态（计划/完成/取消）' AFTER `training_form`,
  MODIFY COLUMN `training_duration` DECIMAL(4,1) DEFAULT NULL
      COMMENT '培训时长（小时，支持0.5精度）',
  DROP COLUMN `next_training_date`,
  DROP COLUMN `reminder_status`,
  ADD INDEX `idx_training_status` (`training_status`);
