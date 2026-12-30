package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 退库单主表
 * <p>
 * 基于出库记录进行退库的单据主表，支持生产余料退回原批次（库存回增），
 * 退库数量不超过出库数量
 * </p>
 * @TableName return_order
 */
@TableName(value = "return_order")
@Data
@EqualsAndHashCode(callSuper = true)
public class ReturnOrder extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 退库单主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 退库单号（格式：TK-YYYYMMDD-NNN，唯一）
     */
    @TableField(value = "return_no")
    private String returnNo;

    /**
     * 关联出库单号
     */
    @TableField(value = "out_order_no")
    private String outOrderNo;

    /**
     * 生产计划编号
     */
    @TableField(value = "production_plan_no")
    private String productionPlanNo;

    /**
     * 关联生产任务ID（work_order.work_order_id）
     */
    @TableField(value = "work_order_id")
    private Long workOrderId;

    /**
     * 关联生产任务编号（冗余，便于查询展示）
     */
    @TableField(value = "work_order_code")
    private String workOrderCode;

    /**
     * 关联生产任务名称（非表字段，查询时按生产任务编号解析填充）
     */
    @TableField(exist = false)
    private String workOrderName;

    /**
     * 生产计划名称（非表字段，查询时按生产计划编号解析填充）
     */
    @TableField(exist = false)
    private String productionPlanName;

    /**
     * 关联制剂名称（查询时从 production_plan 回填，非表字段）
     */
    @TableField(exist = false)
    private String preparationName;

    /**
     * 物料种数
     */
    @TableField(value = "material_count")
    private Integer materialCount;

    /**
     * 退库总量
     */
    @TableField(value = "total_quantity")
    private BigDecimal totalQuantity;

    /**
     * 退库总价（元）
     */
    @TableField(value = "total_amount")
    private BigDecimal totalAmount;

    /**
     * 备注
     */
    @TableField(value = "remark")
    private String remark;

    /**
     * 退库单状态：草稿（不回增库存）/ 已完成（已回增库存）/ 已取消（已回滚库存）
     */
    @TableField(value = "status")
    private String status;

    /**
     * 退料间（退料存放位置，文本）
     */
    @TableField(value = "return_room")
    private String returnRoom;

    // endregion

    // region 检查与人员字段
    // ===================================
    // 检查与人员字段
    // ===================================

    /**
     * 外包装检查结果：合格/不合格（默认合格）
     */
    @TableField(value = "outer_package_check")
    private String outerPackageCheck;

    /**
     * 性状检查结果：合格/不合格（默认合格）
     */
    @TableField(value = "appearance_check")
    private String appearanceCheck;

    /**
     * 退库人姓名（前端下拉选择，存姓名文本）
     */
    @TableField(value = "return_person_name")
    private String returnPersonName;

    /**
     * 验收人姓名（前端下拉选择，存姓名文本）
     */
    @TableField(value = "acceptor_name")
    private String acceptorName;

    /**
     * 审核人姓名（前端下拉选择，存姓名文本）
     */
    @TableField(value = "reviewer_name")
    private String reviewerName;

    /**
     * 退库时间（默认当前时间）
     */
    @TableField(value = "return_time")
    private LocalDateTime returnTime;

    /**
     * PDA扫码状态：待扫码/已确认
     */
    @TableField(value = "scan_status")
    private String scanStatus;

    /**
     * PDA确认人ID
     */
    @TableField(value = "confirm_by")
    private Long confirmBy;

    /**
     * PDA确认时间
     */
    @TableField(value = "confirm_time")
    private LocalDateTime confirmTime;

    /**
     * PDA确认设备编号
     */
    @TableField(value = "confirm_device_no")
    private String confirmDeviceNo;

    // endregion

    // region 操作人与状态字段
    // ===================================
    // 操作人与状态字段
    // ===================================

    /**
     * 操作人ID
     */
    @TableField(value = "operator_id")
    private Long operatorId;

    /**
     * 操作人姓名
     */
    @TableField(value = "operator_name")
    private String operatorName;

    /**
     * 是否已删除（软删除标记）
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