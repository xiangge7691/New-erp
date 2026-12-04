package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * docx 签名位与锁定区绑定实体
 * <p>
 * 一个 docx 文件内的签名位书签（SIGN_*）绑定一个内容控件锁定区（LOCK_*）。
 * 签署时服务端按绑定锁定内容控件，撤销时按绑定解锁。
 * </p>
 *
 * @TableName doc_file_sign_slot
 */
@TableName(value = "doc_file_sign_slot")
@Data
@EqualsAndHashCode(callSuper = true)
public class DocFileSignSlot extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * docx 文件ID（file_info.file_id）
     */
    @TableField(value = "file_id")
    private Long fileId;

    /**
     * 签名位书签名，如 SIGN_R1_xxx
     */
    @TableField(value = "slot_name")
    private String slotName;

    /**
     * 角色编码：R1检查人/R2复核人
     */
    @TableField(value = "role_code")
    private String roleCode;

    /**
     * 签名位展示名称
     */
    @TableField(value = "meaning")
    private String meaning;

    /**
     * 绑定锁定区内容控件tag，如 LOCK_1；NULL表示不锁定
     */
    @TableField(value = "lock_tag")
    private String lockTag;

    /**
     * 排序号
     */
    @TableField(value = "sort_no")
    private Integer sortNo;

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
