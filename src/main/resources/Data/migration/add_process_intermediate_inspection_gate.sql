-- ===================================
-- 生产工序中间品请检门禁（工序完成后触发）
-- 说明：
--   1. 制剂工序模板可配置「本工序完成后需中间品请检，检验合格后方可执行下道工序」；
--   2. 排产时把该配置快照到工单工序计划，避免后续修改模板影响已排产/历史工单；
--   3. 请检单与检验任务记录受控工序引用，供门禁按「工单 + 受控工序」定位中间品检验结论。
-- 注意：本脚本仅需执行一次（MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS）。
-- ===================================

ALTER TABLE `preparation_process_template`
  ADD COLUMN `require_intermediate_inspection` TINYINT NOT NULL DEFAULT 0
      COMMENT '本工序完成后是否需中间品请检并检验合格（合格后方可执行下道工序）：1是/0否' AFTER `key_process_params`,
  ADD COLUMN `intermediate_inspection_items` VARCHAR(500) DEFAULT NULL
      COMMENT '中间品请检默认检验项目（顿号分隔，发起请检时带入）' AFTER `require_intermediate_inspection`;

ALTER TABLE `work_order_process_plan`
  ADD COLUMN `require_intermediate_inspection` TINYINT NOT NULL DEFAULT 0
      COMMENT '排产快照：本工序完成后是否需中间品请检放行：1是/0否' AFTER `scheduled`,
  ADD COLUMN `intermediate_inspection_items` VARCHAR(500) DEFAULT NULL
      COMMENT '排产快照：中间品请检默认检验项目（顿号分隔）' AFTER `require_intermediate_inspection`;

ALTER TABLE `inspection_request`
  ADD COLUMN `process_type_id` BIGINT DEFAULT NULL
      COMMENT '受控工序类型ID（该工序完成后门禁请检时自动带出）' AFTER `batch_number`,
  ADD COLUMN `step_order` INT DEFAULT NULL
      COMMENT '受控工序顺序' AFTER `process_type_id`,
  ADD COLUMN `gate_flag` TINYINT NOT NULL DEFAULT 0
      COMMENT '是否中间品门禁请检：1是/0否' AFTER `step_order`;

ALTER TABLE `inspection_task`
  ADD COLUMN `process_type_id` BIGINT DEFAULT NULL
      COMMENT '对应受控工序类型ID（受控工序完成后门禁请检时带出）' AFTER `object_name`,
  ADD COLUMN `step_order` INT DEFAULT NULL
      COMMENT '对应受控工序顺序（受控工序完成后门禁请检时带出）' AFTER `process_type_id`;

CREATE INDEX `idx_inspection_task_gate`
  ON `inspection_task` (`work_order_id`, `item_category`, `step_order`, `is_deleted`);
