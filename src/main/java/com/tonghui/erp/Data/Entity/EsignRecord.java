package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 电子签名记录表
 * <p>
 * 追加写，不修改；保存签名人快照、签名图、内容摘要与签名时间，
 * 供验签、审计与后续 CA 接入使用。
 * </p>
 *
 * @TableName sys_esign_record
 */
@TableName(value = "sys_esign_record")
@Data
@EqualsAndHashCode(callSuper = true)
public class EsignRecord extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 签名记录ID
     */
    @TableId(value = "record_id", type = IdType.AUTO)
    private Long recordId;

    /**
     * 签名流水号
     */
    @TableField(value = "sign_no")
    private String signNo;

    /**
     * 业务类型（DOC_RECORD 等）
     */
    @TableField(value = "biz_type")
    private String bizType;

    /**
     * 业务ID
     */
    @TableField(value = "biz_id")
    private Long bizId;

    /**
     * 文档模板签名位ID
     */
    @TableField(value = "slot_id")
    private String slotId;

    /**
     * 签署范围：DOC/BLOCK
     */
    @TableField(value = "sign_scope")
    private String signScope;

    /**
     * 锁定区ID
     */
    @TableField(value = "block_id")
    private String blockId;

    // endregion

    // region 签名人信息
    // ===================================
    // 签名人信息
    // ===================================

    /**
     * 签名人人员档案ID
     */
    @TableField(value = "personnel_file_id")
    private Long personnelFileId;

    /**
     * 操作账号ID
     */
    @TableField(value = "user_id")
    private Long userId;

    /**
     * 签名人姓名快照
     */
    @TableField(value = "signer_name")
    private String signerName;

    /**
     * 工号快照
     */
    @TableField(value = "employee_no")
    private String employeeNo;

    /**
     * 岗位快照
     */
    @TableField(value = "position_name")
    private String positionName;

    /**
     * 部门快照
     */
    @TableField(value = "department_name")
    private String departmentName;

    /**
     * 签名含义（检查人/复核人）
     */
    @TableField(value = "meaning")
    private String meaning;

    // endregion

    // region 签名内容
    // ===================================
    // 签名内容
    // ===================================

    /**
     * 签名提供方：LOCAL/CA
     */
    @TableField(value = "provider_code")
    private String providerCode;

    /**
     * 签名状态：VALID/REVOKED
     */
    @TableField(value = "sign_status")
    private String signStatus;

    /**
     * 签名图片文件ID
     */
    @TableField(value = "sign_image_file_id")
    private Long signImageFileId;

    /**
     * CA签名值（预留）
     */
    @TableField(value = "signature_value")
    private String signatureValue;

    /**
     * 签署时内容摘要
     */
    @TableField(value = "content_hash")
    private String contentHash;

    /**
     * 签名时间
     */
    @TableField(value = "signed_time")
    private LocalDateTime signedTime;

    /**
     * 客户端IP
     */
    @TableField(value = "client_ip")
    private String clientIp;

    /**
     * 设备信息
     */
    @TableField(value = "device_info")
    private String deviceInfo;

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
