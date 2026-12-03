package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 电子签名档案表
 * <p>
 * 签名主体为人员档案（personnel_file），一个人员只有一份签名档案；
 * 账号（user）只是操作凭证，更换账号不影响签名归属。
 * </p>
 *
 * @TableName sys_esign_profile
 */
@TableName(value = "sys_esign_profile")
@Data
@EqualsAndHashCode(callSuper = true)
public class EsignProfile extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 签名档案ID
     */
    @TableId(value = "profile_id", type = IdType.AUTO)
    private Long profileId;

    /**
     * 人员档案ID（签名主体）
     */
    @TableField(value = "personnel_file_id")
    private Long personnelFileId;

    /**
     * 关联登录账号ID
     */
    @TableField(value = "user_id")
    private Long userId;

    /**
     * 签名图片文件ID（file_info.file_id）
     */
    @TableField(value = "sign_image_file_id")
    private Long signImageFileId;

    /**
     * 签名图宽（像素）
     */
    @TableField(value = "image_width")
    private Integer imageWidth;

    /**
     * 签名图高（像素）
     */
    @TableField(value = "image_height")
    private Integer imageHeight;

    // endregion

    // region 状态与审计字段
    // ===================================
    // 状态与审计字段
    // ===================================

    /**
     * 状态：0停用/1启用
     */
    @TableField(value = "status")
    private Integer status;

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
