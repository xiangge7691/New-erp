package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 系统权限表
 * @TableName permission
 */
@TableName(value ="permission")
@Data
@EqualsAndHashCode(callSuper = true)
public class Permission extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 权限唯一标识
     */
    @TableId(value = "perm_id", type = IdType.AUTO)
    private Long permId;

    /**
     * 权限键（唯一标识符）
     */
    @TableField(value = "perm_key")
    private String permKey;

    /**
     * 权限名称
     */
    @TableField(value = "perm_name")
    private String permName;

    /**
     * 权限类型
     */
    @TableField(value = "perm_type")
    private Object permType;

    /**
     * 父权限ID
     */
    @TableField(value = "parent_id")
    private Long parentId;

    /**
     * 显示顺序
     */
    @TableField(value = "display_order")
    private Integer displayOrder;

    /**
     * 菜单图标（Iconify 图标名，如 ri:home-4-line；仅菜单类型有值）
     */
    @TableField(value = "icon")
    private String icon;

    // endregion

    // region 状态与审计字段
    // ===================================
    // 状态与审计字段
    // ===================================

    /**
     * 状态：0禁用/1启用
     */
    @TableField(value = "perm_status")
    private Integer permStatus;

    // 添加一个专门用于处理前端status字段的setter方法
    public void setStatus(Integer status) {
        this.permStatus = status;
    }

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