package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Word记录模板表
 * <p>
 * 模板只是「版式 + 签名位/锁定项」的定义，记录实例创建时绑定具体版本。
 * </p>
 *
 * @TableName doc_template
 */
@TableName(value = "doc_template")
@Data
@EqualsAndHashCode(callSuper = true)
public class DocTemplate extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 模板ID
     */
    @TableId(value = "template_id", type = IdType.AUTO)
    private Long templateId;

    /**
     * 模板编码（唯一）
     */
    @TableField(value = "code")
    private String code;

    /**
     * 模板名称
     */
    @TableField(value = "name")
    private String name;

    /**
     * 分类：批记录/检验/设备等
     */
    @TableField(value = "category")
    private String category;

    /**
     * 状态：DRAFT/PUBLISHED/DISABLED
     */
    @TableField(value = "status")
    private String status;

    /**
     * 当前发布版本ID
     */
    @TableField(value = "current_version_id")
    private Long currentVersionId;

    /**
     * 原始 docx 文件ID
     */
    @TableField(value = "source_file_id")
    private Long sourceFileId;

    /**
     * 备注
     */
    @TableField(value = "remark")
    private String remark;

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
