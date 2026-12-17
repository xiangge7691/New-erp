package com.tonghui.erp.Common.Dto.Production;

import lombok.Data;

/**
 * 中间品门禁请检创建请求
 * <p>
 * 由生产任务/工序执行页对受控工序一键发起中间品请检时使用，
 * 后端按受控工序计划自动带出请检单信息并生成检验任务。
 * </p>
 */
@Data
public class GateInspectionCreateDto {

    /** 工单ID（必填） */
    private Long workOrderId;

    /** 受控工序类型ID（与 stepOrder 至少传一个） */
    private Long processTypeId;

    /** 受控工序顺序（与 processTypeId 至少传一个） */
    private Integer stepOrder;
}
