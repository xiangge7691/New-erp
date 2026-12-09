-- ===================================
-- 货物验收单：补齐文件槽位配置（入库单、验收文件）
-- 文件：add_acceptance_order_file_kinds.sql
-- 说明：
--   1) 入库单（INBOUND_ORDER）槽位已注册在 BizFileType.ACCEPTANCE_ORDER，
--      但缺少 file_requirement_config 行，放行审核/批记录文件清单不会显示；
--   2) 新增验收文件（ACCEPTANCE_FILE）槽位，登记为可选（OPTIONAL），
--      不参与放行的必传/缺件统计；
--   3) 使用 INSERT IGNORE，以唯一键 (scope, scope_key, biz_type, file_kind) 幂等，可重复执行。
-- 执行前请先备份 file_requirement_config（本地/测试/生产各执行一次）。
-- ===================================

INSERT IGNORE INTO `file_requirement_config`
  (`scope`, `scope_key`, `biz_type`, `file_kind`, `requirement`, `stage`, `display_name`, `remark`)
VALUES
  ('GLOBAL','','ACCEPTANCE_ORDER','INBOUND_ORDER','OPTIONAL','验收','入库单','入库时'),
  ('GLOBAL','','ACCEPTANCE_ORDER','ACCEPTANCE_FILE','OPTIONAL','验收','验收文件',NULL);

-- 校验：货物验收单当前的文件槽位配置
SELECT id, scope, scope_key, biz_type, file_kind, requirement, stage, display_name, remark
  FROM file_requirement_config
 WHERE biz_type = 'ACCEPTANCE_ORDER'
   AND is_deleted = 0
 ORDER BY id;
