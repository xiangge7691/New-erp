package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;

import java.util.List;
import java.util.Map;

/**
 * 生产工序中间品请检门禁服务
 * <p>
 * 规则：制剂工序模板可将某道工序配置为受控工序（require_intermediate_inspection=1），
 * 进入该工序及其后续工序执行前，必须先完成中间产品请检且检验结论为合格。
 * 门禁状态实时依据检验任务与检验记录结论计算，不落冗余放行标记。
 * </p>
 */
public interface ProcessInspectionGateService {

    /**
     * 评估工单下各工序的门禁状态
     *
     * @param workOrderId 工单ID
     * @return 工序顺序 → 门禁状态（含无需门禁的工序，passed=true）
     */
    Map<Integer, InspectionGateDto> evaluateByStepOrder(Long workOrderId);

    /**
     * 评估指定工序执行前的门禁状态
     * <p>汇总该工序及之前所有受控工序，任一受控工序未检验合格即返回阻断信息。</p>
     *
     * @param workOrderId 工单ID
     * @param stepOrder   目标工序顺序
     * @return 门禁状态
     */
    InspectionGateDto evaluate(Long workOrderId, Integer stepOrder);

    /**
     * 断言指定工序已通过中间品门禁
     * <p>未通过时抛出 IllegalArgumentException，消息为可读的阻断原因。</p>
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID（工序顺序为空时用于兜底定位）
     * @param stepOrder     工序顺序
     */
    void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder);

    /**
     * 查询工单的全部受控工序计划（不含草稿，按工序顺序升序）
     *
     * @param workOrderId 工单ID
     * @return 受控工序计划列表
     */
    List<WorkOrderProcessPlan> listGatePlans(Long workOrderId);

    /**
     * 定位指定工序对应的受控工序计划
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID（可空）
     * @param stepOrder     工序顺序（可空）
     * @return 受控工序计划；未配置门禁或未匹配返回 null
     */
    WorkOrderProcessPlan findGatePlan(Long workOrderId, Long processTypeId, Integer stepOrder);

    /**
     * 按工序引用或工序名称匹配受控工序计划
     * <p>请检单创建时用于自动回填工序引用与门禁标记：优先按工序类型/顺序匹配，
     * 均未传时按请检单填写的工序名称与受控工序名称匹配。</p>
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID（可空）
     * @param stepOrder     工序顺序（可空）
     * @param processName   工序名称（可空）
     * @return 受控工序计划；未匹配返回 null
     */
    WorkOrderProcessPlan matchGatePlan(Long workOrderId, Long processTypeId, Integer stepOrder, String processName);

    /**
     * 组装中间品门禁请检单（未保存）
     * <p>带出工单/制剂/批号、工序、默认检验项目、请检部门（工序配置室）与当前登录请检人。</p>
     *
     * @param order 工单
     * @param plan  受控工序计划
     * @return 请检单实体（未设置编号与ID）
     */
    InspectionRequest buildGateInspectionRequest(WorkOrder order, WorkOrderProcessPlan plan);
}
