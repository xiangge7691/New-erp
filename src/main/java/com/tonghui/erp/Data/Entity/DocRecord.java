package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Word记录实例表
 * <p>
 * 记录实例保存可编辑的 HTML 快照；签名由服务端插入并写锁定哈希，
 * 锁定后 HTML 保持冻结，供验签与归档使用。
 * </p>
 *
 * @TableName doc_record
 */
@TableName(value = "doc_record")
@Data
@EqualsAndHashCode(callSuper = true)
public class DocRecord extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 记录ID
     */
    @TableId(value = "record_id", type = IdType.AUTO)
    private Long recordId;

    /**
     * 记录编号（唯一）
     */
    @TableField(value = "record_no")
    private String recordNo;

    /**
     * 模板ID
     */
    @TableField(value = "template_id")
    private Long templateId;

    /**
     * 模板版本ID
     */
    @TableField(value = "template_version_id")
    private Long templateVersionId;

    /**
     * 记录标题
     */
    @TableField(value = "title")
    private String title;

    /**
     * 关联业务类型
     */
    @TableField(value = "biz_type")
    private String bizType;

    /**
     * 关联业务ID
     */
    @TableField(value = "biz_id")
    private Long bizId;

    /**
     * 状态：DRAFT/SIGNING/LOCKED
     */
    @TableField(value = "status")
    private String status;

    /**
     * 当前HTML快照
     */
    @TableField(value = "html")
    private String html;

    /**
     * 纸张大小/方向/页边距 JSON
     */
    @TableField(value = "page_json")
    private String pageJson;

    /**
     * 整篇摘要
     */
    @TableField(value = "content_hash")
    private String contentHash;

    /**
     * 归档PDF文件ID
     */
    @TableField(value = "pdf_file_id")
    private Long pdfFileId;

    /**
     * 已签数量
     */
    @TableField(value = "signed_count")
    private Integer signedCount;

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
