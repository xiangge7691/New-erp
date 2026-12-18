package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产工序中间品请检门禁服务
 * <p>
 * 规则：制剂工序模板可将某道工序 A 配置为受控工序（require_intermediate_inspection=1），
 * 工序 A 完成后提醒发起中间品请检；在 A 的中间产品检验结论为「合格」之前，
 * A 之后的工序不得执行。门禁状态实时依据工单执行记录、检验任务与检验记录结论计算，
 * 不落冗余放行标记。
 * </p>
 */
public interface ProcessInspectionGateService {

    /**
     * 评估工单下各工序的门禁状态
     * <p>受控工序行返回完成后请检提醒（未完成返回 NOT_COMPLETED）；受控工序之后的工序
     * 返回前序受控工序的阻断/放行信息。</p>
     *
     * @param workOrderId 工单ID
     * @return 工序顺序 → 门禁状态
     */
    Map<Integer, InspectionGateDto> evaluateByStepOrder(Long workOrderId);

    /**
     * 评估指定工序的门禁状态（用于页面展示）
     *
     * @param workOrderId 工单ID
     * @param stepOrder   目标工序顺序
     * @return 门禁状态
     */
    InspectionGateDto evaluate(Long workOrderId, Integer stepOrder);

    /**
     * 评估指定受控工序自身（完成后）的请检/检验状态
     * <p>不受前序受控工序阻断影响，用于一键请检时校验受控工序本身是否已完成、能否发起请检。</p>
     *
     * @param workOrderId   工单ID
     * @param processTypeId 受控工序类型ID（可空）
     * @param stepOrder     受控工序顺序（可空）
     * @return 受控工序自身门禁状态；未配置门禁返回 NOT_REQUIRED
     */
    InspectionGateDto evaluateGateOwnStatus(Long workOrderId, Long processTypeId, Integer stepOrder);

    /**
     * 断言指定工序已通过前置中间品请检门禁
     * <p>仅校验严格前序的受控工序；未通过时抛出 IllegalArgumentException，消息为可读阻断原因。</p>
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID（工序顺序为空时用于兜底定位）
     * @param stepOrder     工序顺序
     */
    void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder);

    /**
     * 断言指定工序已通过前置中间品请检门禁（支持预览本次批量保存将完成的工序）
     * <p>批量保存同时完成受控工序 A 并开始下道工序时，需要通过 previewCompletedSteps 把 A 视作已完成参与判定。</p>
     *
     * @param workOrderId           工单ID
     * @param processTypeId         工序类型ID
     * @param stepOrder             工序顺序
     * @param previewCompletedSteps 本次保存将完成的工序顺序集合（可空）
     */
    void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder, Set<Integer> previewCompletedSteps);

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
     * <p>带出工单/制剂/批号、受控工序（已完成的工序 A）、默认检验项目、请检部门（工序配置室）与当前登录请检人。</p>
     *
     * @param order 工单
     * @param plan  受控工序计划
     * @return 请检单实体（未设置编号与ID）
     */
    InspectionRequest buildGateInspectionRequest(WorkOrder order, WorkOrderProcessPlan plan);
}
