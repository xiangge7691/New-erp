package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 工单工序执行记录表
 * @TableName work_order_process_execution
 */
@TableName(value = "work_order_process_execution")
@Data
@EqualsAndHashCode(callSuper = true)
public class WorkOrderProcessExecution extends AuditEntity {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 主键ID
     * <p>兼容「实际生产」页签按排产详情回传的 executionId</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    @JsonAlias("executionId")
    private Long id;

    /**
     * 关联工单ID
     */
    @TableField(value = "work_order_id")
    private Long workOrderId;

    /**
     * 排产计划行ID
     */
    @TableField(value = "plan_id")
    private Long planId;

    /**
     * 排产批次ID
     */
    @TableField(value = "plan_batch_id")
    private Long planBatchId;

    /**
     * 批次序号
     */
    @TableField(value = "batch_no")
    private Integer batchNo;

    /**
     * 工序类型ID
     */
    @TableField(value = "process_type_id")
    private Long processTypeId;

    /**
     * 配置室ID
     */
    @TableField(value = "room_id")
    private Integer roomId;

    /**
     * 使用设备ID
     */
    @TableField(value = "equipment_id")
    private Integer equipmentId;

    /**
     * 实际班组ID
     */
    @TableField(value = "team_id")
    private Long teamId;

    /**
     * 工序顺序
     */
    @TableField(value = "step_order")
    private Integer stepOrder;

    // endregion

    // region 业务字段
    // ===================================
    // 业务字段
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
     * 开始时间
     * <p>兼容「实际生产」页签的 actualStartTime 字段</p>
     */
    @TableField(value = "start_time")
    @JsonAlias("actualStartTime")
    private LocalDateTime startTime;

    /**
     * 结束时间
     * <p>兼容「实际生产」页签的 actualEndTime 字段</p>
     */
    @TableField(value = "end_time")
    @JsonAlias("actualEndTime")
    private LocalDateTime endTime;

    /**
     * 加工数量
     * <p>兼容「实际生产」页签的 actualQty 字段</p>
     */
    @TableField(value = "process_qty")
    @JsonAlias("actualQty")
    private BigDecimal processQty;

    /**
     * 计量单位ID（快照自工序模板）
     */
    @TableField(value = "unit_id")
    private Long unitId;

    /**
     * 关键工艺参数
     */
    @TableField(value = "key_process_params")
    private String keyProcessParams;

    /**
     * 状态（待执行/执行中/已完成）
     * <p>
     * 由开始/结束时间推导并落库：开始与结束时间齐全=已完成，仅有开始时间=执行中，
     * 均未填写=待执行。前端传入值不生效。
     * </p>
     */
    @TableField(value = "status")
    private String status;

    /**
     * 是否已锁定（完工后锁定，禁止再修改）
     */
    @TableField(value = "locked")
    private Integer locked;

    /**
     * 完工时间
     */
    @TableField(value = "completed_time")
    private LocalDateTime completedTime;

    /**
     * PDA是否已提交：0否/1是
     */
    @TableField(value = "pda_submitted")
    private Integer pdaSubmitted;

    /**
     * PDA提交人ID
     */
    @TableField(value = "pda_submit_by")
    private Long pdaSubmitBy;

    /**
     * PDA提交时间
     */
    @TableField(value = "pda_submit_time")
    private LocalDateTime pdaSubmitTime;

    /**
     * PDA设备编号
     */
    @TableField(value = "pda_device_no")
    private String pdaDeviceNo;

    /**
     * 是否手填时间：0否/1是
     */
    @TableField(value = "manual_time")
    private Integer manualTime;

    /**
     * 手填时间原因
     */
    @TableField(value = "manual_reason")
    private String manualReason;

    /**
     * 客户端幂等ID
     */
    @TableField(value = "client_request_id")
    private String clientRequestId;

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

    // region 关联显示字段（不映射数据库）
    // ===================================
    // 关联显示字段
    // ===================================

    /**
     * 工序类型名称（关联process_type表）
     */
    @TableField(exist = false)
    private String processTypeName;

    /**
     * 工序编码（关联process_type表）
     */
    @TableField(exist = false)
    private String processCode;

    /**
     * 配置室名称（关联room_info表）
     */
    @TableField(exist = false)
    private String roomName;

    /**
     * 设备名称（关联equipment表）
     */
    @TableField(exist = false)
    private String equipmentName;

    /**
     * 计量单位
     */
    @TableField(exist = false)
    private String unitName;

    /**
     * 计量单位符号（如 kg）
     */
    @TableField(exist = false)
    private String unitSymbol;

    /**
     * 制剂工序模版ID（关联preparation_process_template表，按制剂+工序类型+工序顺序匹配）
     */
    @TableField(exist = false)
    private Long templateId;

    /**
     * 工单编号（关联work_order表）
     */
    @TableField(exist = false)
    private String workOrderCode;

    /**
     * 制剂名称（关联work_order表）
     */
    @TableField(exist = false)
    private String preparationName;

    /**
     * 批号（关联work_order表）
     */
    @TableField(exist = false)
    private String batchNumber;

    /**
     * 排产批次名称（关联work_order_process_plan_batch表）
     */
    @TableField(exist = false)
    private String planBatchName;

    /**
     * 计划开始时间（批次优先，无批次时取工序计划）
     */
    @TableField(exist = false)
    private LocalDateTime planStartTime;

    /**
     * 计划结束时间（批次优先，无批次时取工序计划）
     */
    @TableField(exist = false)
    private LocalDateTime planEndTime;

    /**
     * 计划用时（分钟，批次优先，无批次时取工序计划）
     */
    @TableField(exist = false)
    private Integer planDurationMinutes;

    /**
     * 计划数量（批次优先，无批次时取工序计划）
     */
    @TableField(exist = false)
    private BigDecimal planQty;

    /**
     * 该执行记录已生成的绩效记录数
     */
    @TableField(exist = false)
    private Integer performanceRecordCount;

    // endregion

    /**
     * 实际参与人（不映射数据库）
     * <p>尚未登记实际参与人时，查询接口会以排产参与人兜底填充，见 participantsFromPlan</p>
     */
    @TableField(exist = false)
    private java.util.List<WorkOrderProcessExecutionParticipant> participants;

    /**
     * 参与人是否来自排产兜底（不映射数据库）
     * <p>true 表示该行尚未登记实际参与人，participants 为排产人员，仅供展示与默认值使用；
     * false 表示为已登记的实际参与人。</p>
     */
    @TableField(exist = false)
    private Boolean participantsFromPlan;

    /**
     * 中间品请检门禁信息（不映射数据库，查询时填充）
     * <p>受控工序返回完成后请检提醒（未完成 NOT_COMPLETED），其后续工序返回阻断/放行信息</p>
     */
    @TableField(exist = false)
    private com.tonghui.erp.Common.Dto.Production.InspectionGateDto inspectionGate;

}
