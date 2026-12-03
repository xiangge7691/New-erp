package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * Word记录模板版本表
 * <p>
 * 发布后版本冻结，已创建的记录继续引用旧版本，保证验签可追溯。
 * </p>
 *
 * @TableName doc_template_version
 */
@TableName(value = "doc_template_version")
@Data
@EqualsAndHashCode(callSuper = true)
public class DocTemplateVersion extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 版本ID
     */
    @TableId(value = "version_id", type = IdType.AUTO)
    private Long versionId;

    /**
     * 模板ID
     */
    @TableField(value = "template_id")
    private Long templateId;

    /**
     * 版本号，从1递增
     */
    @TableField(value = "version_no")
    private Integer versionNo;

    /**
     * 本版本 docx 文件ID
     */
    @TableField(value = "source_file_id")
    private Long sourceFileId;

    /**
     * 解析出的文档模型（预留）
     */
    @TableField(value = "content_json")
    private String contentJson;

    /**
     * 渲染HTML（含 data-el）
     */
    @TableField(value = "html")
    private String html;

    /**
     * 角色/签名位/锁定项 JSON
     */
    @TableField(value = "config_json")
    private String configJson;

    /**
     * 纸张大小/方向/页边距 JSON
     */
    @TableField(value = "page_json")
    private String pageJson;

    /**
     * 状态：DRAFT/PUBLISHED
     */
    @TableField(value = "status")
    private String status;

    /**
     * 发布人
     */
    @TableField(value = "published_by")
    private Long publishedBy;

    /**
     * 发布时间
     */
    @TableField(value = "published_time")
    private LocalDateTime publishedTime;

    // endregion

    // region 状态与审计字段
    // ===================================
    // 状态与审计字段
    // ===================================

    /**
     * 是否已删除
     */
    @TableField(value = "is_deleted")
    private Integer isDeleted;

    /**
     * 乐观锁版本号
     */
    @TableField(value = "version")
    private Integer version;

    // endregion
}
