-- ===================================
-- docx 签名位与锁定区绑定表
-- 说明：记录每个 docx 文件内签名位书签（SIGN_*）绑定的内容控件锁定区（LOCK_*），
--       签署时服务端按该绑定锁定区域，撤销时按该绑定解锁。
-- 注意：手动执行；项目未接入 Flyway
-- ===================================

CREATE TABLE IF NOT EXISTS `doc_file_sign_slot` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `file_id`      BIGINT       NOT NULL COMMENT 'docx 文件ID（file_info.file_id）',
  `slot_name`    VARCHAR(64)  NOT NULL COMMENT '签名位书签名，如 SIGN_R1_xxx',
  `role_code`    VARCHAR(16)  NULL     COMMENT '角色编码：R1检查人/R2复核人',
  `meaning`      VARCHAR(100) NULL     COMMENT '签名位展示名称',
  `lock_tag`     VARCHAR(64)  NULL     COMMENT '绑定锁定区内容控件tag，如 LOCK_1；NULL表示不锁定',
  `sort_no`      INT          NOT NULL DEFAULT 0 COMMENT '排序号',
  `created_by`   BIGINT       NULL,
  `created_time` DATETIME     NULL,
  `updated_by`   BIGINT       NULL,
  `updated_time` DATETIME     NULL,
  `is_deleted`   TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已删除：0否/1是',
  `version`      INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_doc_file_sign_slot` (`file_id`, `slot_name`),
  KEY `idx_doc_file_sign_slot_file` (`file_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='docx签名位与锁定区绑定';
