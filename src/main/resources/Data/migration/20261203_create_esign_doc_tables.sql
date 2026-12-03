-- ===================================
-- 电子签名 + Word 记录模板 建表脚本
-- 版本：V1（不含字段键值对）
-- 说明：手动执行；项目未接入 Flyway
-- ===================================

-- -----------------------------------
-- 1. 电子签名档案（签名主体 = 人员档案）
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `sys_esign_profile` (
  `profile_id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '签名档案ID',
  `personnel_file_id`   BIGINT       NOT NULL COMMENT '人员档案ID（签名主体）',
  `user_id`             BIGINT       NULL     COMMENT '关联登录账号ID',
  `sign_image_file_id`  BIGINT       NULL     COMMENT '签名图片文件ID（file_info.file_id）',
  `image_width`         INT          NULL     COMMENT '签名图宽（像素）',
  `image_height`        INT          NULL     COMMENT '签名图高（像素）',
  `status`              TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：0停用/1启用',
  `created_by`          BIGINT       NULL,
  `created_time`        DATETIME     NULL,
  `updated_by`          BIGINT       NULL,
  `updated_time`        DATETIME     NULL,
  `is_deleted`          TINYINT      NOT NULL DEFAULT 0,
  `version`             INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`profile_id`),
  UNIQUE KEY `uk_esign_personnel` (`personnel_file_id`),
  KEY `idx_esign_profile_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名档案';

-- -----------------------------------
-- 2. 电子签名记录（追加写，不修改）
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `sys_esign_record` (
  `record_id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '签名记录ID',
  `sign_no`               VARCHAR(50)  NOT NULL COMMENT '签名流水号 ES-yyyyMMdd-NNNN',
  `biz_type`              VARCHAR(64)  NOT NULL COMMENT '业务类型：DOC_RECORD 等',
  `biz_id`                BIGINT       NOT NULL COMMENT '业务ID',
  `slot_id`               VARCHAR(64)  NULL     COMMENT '文档模板签名位ID',
  `sign_scope`            VARCHAR(16)  NOT NULL DEFAULT 'DOC' COMMENT '签署范围：DOC/BLOCK',
  `block_id`              VARCHAR(64)  NULL     COMMENT '锁定区ID',
  `personnel_file_id`     BIGINT       NOT NULL COMMENT '签名人人员档案ID',
  `user_id`               BIGINT       NULL     COMMENT '操作账号ID',
  `signer_name`           VARCHAR(50)  NULL     COMMENT '签名人姓名快照',
  `employee_no`           VARCHAR(50)  NULL     COMMENT '工号快照',
  `position_name`         VARCHAR(100) NULL     COMMENT '岗位快照',
  `department_name`       VARCHAR(100) NULL     COMMENT '部门快照',
  `meaning`               VARCHAR(100) NULL     COMMENT '签名含义（检查人/复核人）',
  `provider_code`         VARCHAR(32)  NOT NULL DEFAULT 'LOCAL' COMMENT '签名提供方：LOCAL/CA',
  `sign_status`           VARCHAR(16)  NOT NULL DEFAULT 'VALID' COMMENT '签名状态：VALID/REVOKED',
  `sign_image_file_id`    BIGINT       NULL     COMMENT '签名图片文件ID',
  `signature_value`       LONGTEXT     NULL     COMMENT 'CA签名值（预留）',
  `content_hash`          CHAR(64)     NULL     COMMENT '签署时内容摘要',
  `signed_time`           DATETIME     NULL     COMMENT '签名时间',
  `client_ip`             VARCHAR(64)  NULL     COMMENT '客户端IP',
  `device_info`           VARCHAR(255) NULL     COMMENT '设备信息',
  `created_by`            BIGINT       NULL,
  `created_time`          DATETIME     NULL,
  `updated_by`            BIGINT       NULL,
  `updated_time`          DATETIME     NULL,
  `is_deleted`            TINYINT      NOT NULL DEFAULT 0,
  `version`               INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`record_id`),
  UNIQUE KEY `uk_esign_sign_no` (`sign_no`),
  KEY `idx_esign_biz` (`biz_type`, `biz_id`),
  KEY `idx_esign_personnel` (`personnel_file_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名记录';

-- -----------------------------------
-- 3. Word 记录模板
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `doc_template` (
  `template_id`        BIGINT       NOT NULL AUTO_INCREMENT COMMENT '模板ID',
  `code`               VARCHAR(64)  NOT NULL COMMENT '模板编码',
  `name`               VARCHAR(200) NOT NULL COMMENT '模板名称',
  `category`           VARCHAR(64)  NULL     COMMENT '分类：批记录/检验/设备等',
  `status`             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
  `current_version_id` BIGINT       NULL     COMMENT '当前发布版本ID',
  `source_file_id`     BIGINT       NULL     COMMENT '原始 docx 文件ID',
  `remark`             VARCHAR(500) NULL,
  `created_by`         BIGINT       NULL,
  `created_time`       DATETIME     NULL,
  `updated_by`         BIGINT       NULL,
  `updated_time`       DATETIME     NULL,
  `is_deleted`         TINYINT      NOT NULL DEFAULT 0,
  `version`            INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`template_id`),
  UNIQUE KEY `uk_doc_template_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Word记录模板';

-- -----------------------------------
-- 4. 模板版本
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `doc_template_version` (
  `version_id`       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '版本ID',
  `template_id`      BIGINT       NOT NULL COMMENT '模板ID',
  `version_no`       INT          NOT NULL COMMENT '版本号，从1递增',
  `source_file_id`   BIGINT       NULL     COMMENT '本版本 docx 文件ID',
  `content_json`     LONGTEXT     NULL     COMMENT '解析出的文档模型（预留）',
  `html`             LONGTEXT     NOT NULL COMMENT '渲染HTML（含 data-el）',
  `config_json`      LONGTEXT     NOT NULL COMMENT '角色/签名位/锁定项',
  `page_json`        VARCHAR(500) NULL     COMMENT '纸张大小/方向/页边距（twips）',
  `status`           VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED',
  `published_by`     BIGINT       NULL,
  `published_time`   DATETIME     NULL,
  `created_by`       BIGINT       NULL,
  `created_time`     DATETIME     NULL,
  `updated_by`       BIGINT       NULL,
  `updated_time`     DATETIME     NULL,
  `is_deleted`       TINYINT      NOT NULL DEFAULT 0,
  `version`          INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`version_id`),
  UNIQUE KEY `uk_doc_tpl_version` (`template_id`, `version_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Word记录模板版本';

-- -----------------------------------
-- 5. 记录实例
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `doc_record` (
  `record_id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `record_no`           VARCHAR(50)  NOT NULL COMMENT '记录编号 DR-yyyyMMdd-NNNN',
  `template_id`         BIGINT       NOT NULL,
  `template_version_id` BIGINT       NOT NULL,
  `title`               VARCHAR(200) NOT NULL,
  `biz_type`            VARCHAR(64)  NULL     COMMENT '关联业务类型',
  `biz_id`              BIGINT       NULL     COMMENT '关联业务ID',
  `status`              VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SIGNING/LOCKED',
  `html`                LONGTEXT     NOT NULL COMMENT '当前HTML快照',
  `page_json`           VARCHAR(500) NULL     COMMENT '纸张大小/方向/页边距',
  `content_hash`        CHAR(64)     NULL     COMMENT '整篇摘要',
  `pdf_file_id`         BIGINT       NULL     COMMENT '归档PDF文件ID',
  `signed_count`        INT          NOT NULL DEFAULT 0 COMMENT '已签数量',
  `created_by`          BIGINT       NULL,
  `created_time`        DATETIME     NULL,
  `updated_by`          BIGINT       NULL,
  `updated_time`        DATETIME     NULL,
  `is_deleted`          TINYINT      NOT NULL DEFAULT 0,
  `version`             INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (`record_id`),
  UNIQUE KEY `uk_doc_record_no` (`record_no`),
  KEY `idx_doc_record_tpl` (`template_id`, `template_version_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Word记录实例';

-- -----------------------------------
-- 6. 记录锁定快照
-- -----------------------------------
CREATE TABLE IF NOT EXISTS `doc_record_lock` (
  `lock_id`         BIGINT      NOT NULL AUTO_INCREMENT,
  `record_id`       BIGINT      NOT NULL COMMENT '记录ID',
  `lock_key`        VARCHAR(64) NOT NULL COMMENT '锁定项ID：DOC 或模板锁定项ID',
  `element_hashes`  LONGTEXT    NOT NULL COMMENT 'JSON: {elId: sha256}',
  `locked_by`       BIGINT      NULL     COMMENT '触发锁定的签名记录ID',
  `locked_time`     DATETIME    NULL,
  PRIMARY KEY (`lock_id`),
  UNIQUE KEY `uk_doc_record_lock` (`record_id`, `lock_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Word记录锁定快照';

-- -----------------------------------
-- 7. 签名记录增加签名位字段（已有表时执行）
-- -----------------------------------
-- ALTER TABLE `sys_esign_record` ADD COLUMN `slot_id` VARCHAR(64) NULL COMMENT '文档模板签名位ID' AFTER `biz_id`;
