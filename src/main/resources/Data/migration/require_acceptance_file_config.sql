-- ===================================
-- 验收文件（ACCEPTANCE_FILE）提升为必传
-- 文件：require_acceptance_file_config.sql
-- 口径：
--   1) 仅采购/物料验收单（source_type 非“成品入库”）要求验收文件；
--   2) 产品信息汇总与审核放行共用本配置；
--   3) 成品入库来源验收单、已作废验收单不校验。
-- 幂等：
--   - 行不存在          -> 插入 GLOBAL REQUIRED；
--   - 行存在但 OPTIONAL -> 更新为 REQUIRED；
--   - 行存在但软删除     -> 恢复并置 REQUIRED；
--   - 非 GLOBAL 的同类配置 -> 软删除，避免产品汇总重复计数。
-- 执行前请先备份 file_requirement_config。
-- ===================================

-- 1) 规范 GLOBAL 行：覆盖“不存在 / OPTIONAL / 软删除”三种情况
INSERT INTO `file_requirement_config`
  (`scope`, `scope_key`, `biz_type`, `file_kind`, `requirement`, `stage`,
   `display_name`, `remark`, `is_deleted`, `version`)
VALUES
  ('GLOBAL', '', 'ACCEPTANCE_ORDER', 'ACCEPTANCE_FILE', 'REQUIRED', '验收',
   '验收文件', '采购/物料验收单必传；成品入库来源不校验', 0, 1)
ON DUPLICATE KEY UPDATE
  `requirement`  = 'REQUIRED',
  `stage`        = '验收',
  `display_name` = '验收文件',
  `remark`       = '采购/物料验收单必传；成品入库来源不校验',
  `is_deleted`   = 0,
  `version`      = `version` + 1,
  `updated_time` = CURRENT_TIMESTAMP;

-- 2) 停用非 GLOBAL 的同类配置：
--    产品汇总不做 scope 去重，多条同 bizType+fileKind 配置会重复计数
UPDATE `file_requirement_config`
   SET `is_deleted`   = 1,
       `version`      = `version` + 1,
       `updated_time` = CURRENT_TIMESTAMP
 WHERE `biz_type`  = 'ACCEPTANCE_ORDER'
   AND `file_kind` = 'ACCEPTANCE_FILE'
   AND `is_deleted` = 0
   AND NOT (`scope` = 'GLOBAL' AND `scope_key` = '');

-- 3) 校验：应只剩 1 行 GLOBAL / REQUIRED / is_deleted=0
SELECT id, scope, scope_key, biz_type, file_kind, requirement, stage,
       display_name, remark, is_deleted, version
  FROM file_requirement_config
 WHERE biz_type = 'ACCEPTANCE_ORDER'
   AND file_kind = 'ACCEPTANCE_FILE'
 ORDER BY id;
