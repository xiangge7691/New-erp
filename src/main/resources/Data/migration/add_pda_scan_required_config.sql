-- ===================================
-- 库存管理·是否必须 PDA 扫码入库 / 出库 配置项初始化
-- 1) stock.pda.required.inbound  是否必须 PDA 扫码入库（默认 false）
-- 2) stock.pda.required.outbound 是否必须 PDA 扫码出库（默认 false）
-- 说明：
--   - INSERT IGNORE 幂等，已存在（含管理员修改过）的配置不会被覆盖
--   - 配置页 value_type=bool 自动渲染为开关，值为 'true'/'false'
--   - 开启后仅拦截网页端直接入库/直接出库/确认出库，PDA 扫码流程不变；
--     审核放行自动生成成品入库不受入库开关限制
-- ===================================

INSERT IGNORE INTO `system_config`
  (`config_key`, `config_value`, `config_name`, `config_group`, `value_type`, `remark`, `status`, `is_deleted`, `version`)
VALUES
  ('stock.pda.required.inbound',  'false', '是否必须PDA扫码入库', '库存管理', 'bool',
   '开启后禁止网页端直接入库及手工确认入库，入库单须通过PDA打印标签、扫码并签名确认后生效；审核放行自动生成的成品入库不受限制', 1, 0, 0),
  ('stock.pda.required.outbound', 'false', '是否必须PDA扫码出库', '库存管理', 'bool',
   '开启后禁止网页端直接出库及手工确认出库，出库单须通过PDA逐条扫码并签名确认后生效', 1, 0, 0);
