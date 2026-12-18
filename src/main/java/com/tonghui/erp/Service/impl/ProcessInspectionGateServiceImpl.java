package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.ProcessType;
import com.tonghui.erp.Data.Entity.RoomInfo;
import com.tonghui.erp.Data.Entity.Unit;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;
import com.tonghui.erp.Data.mapper.InspectionRecordMapper;
import com.tonghui.erp.Data.mapper.InspectionRequestMapper;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.PreparationProcessTemplateMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.RoomInfoMapper;
import com.tonghui.erp.Data.mapper.UnitMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessPlanMapper;
import com.tonghui.erp.Service.ProcessInspectionGateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生产工序中间品请检门禁服务实现
 * <p>
 * 门禁口径（完成后触发）：
 * <ul>
 *   <li>受控工序：工单排产计划对应模板开启 require_intermediate_inspection=1 的工序 A
 *       （以制剂工序模板当前配置为准，模板缺失时回退排产快照；草稿与正式保存的排产均参与判定）；</li>
 *   <li>受控工序 A 完成后，在 A 行提醒发起中间品请检（状态 NOT_REQUESTED/TESTING/FAILED/PASSED）；
 *       A 尚未完成时状态为 NOT_COMPLETED，不做提醒也不阻断；</li>
 *   <li>阻断范围：A 完成后，A 之后的所有工序（工序顺序严格大于 A）必须等 A 的中间产品检验合格
 *       （最近一次未作废检验任务的检验记录结论为「合格」）后才能执行；</li>
 *   <li>阻断判断只看严格前序的受控工序（stepOrder 小于目标工序），受控工序自身执行不受自身门禁阻断。</li>
 * </ul>
 * </p>
 */
@Service
public class ProcessInspectionGateServiceImpl implements ProcessInspectionGateService {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /** 中间产品被检品属性 */
    private static final String ITEM_CATEGORY_INTERMEDIATE = "中间产品";

    /** 检验结论：合格 */
    private static final String CONCLUSION_PASSED = "合格";

    /** 检验结论：不合格 */
    private static final String CONCLUSION_FAILED = "不合格";

    /** 检验任务状态：已作废 */
    private static final String TASK_STATUS_CANCELLED = "已作废";

    /** 门禁状态：无需门禁 */
    public static final String GATE_NOT_REQUIRED = "NOT_REQUIRED";

    /** 门禁状态：受控工序尚未完成（完成后才提醒请检） */
    public static final String GATE_NOT_COMPLETED = "NOT_COMPLETED";

    /** 门禁状态：受控工序已完成，未请检 */
    public static final String GATE_NOT_REQUESTED = "NOT_REQUESTED";

    /** 门禁状态：检验中 */
    public static final String GATE_TESTING = "TESTING";

    /** 门禁状态：检验合格 */
    public static final String GATE_PASSED = "PASSED";

    /** 门禁状态：检验不合格 */
    public static final String GATE_FAILED = "FAILED";

    /** 默认中间品请检检验项目（模板未配置时兜底） */
    private static final String DEFAULT_INSPECTION_ITEMS = "性状";

    // endregion

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /** 排产计划 Mapper */
    @Autowired
    private WorkOrderProcessPlanMapper planMapper;

    /** 工序执行记录 Mapper（判断受控工序是否已完成） */
    @Autowired
    private WorkOrderProcessExecutionMapper executionMapper;

    /** 检验任务 Mapper */
    @Autowired
    private InspectionTaskMapper taskMapper;

    /** 请检记录 Mapper */
    @Autowired
    private InspectionRequestMapper requestMapper;

    /** 检验记录 Mapper */
    @Autowired
    private InspectionRecordMapper recordMapper;

    /** 工序类型 Mapper */
    @Autowired
    private ProcessTypeMapper processTypeMapper;

    /** 房间信息 Mapper */
    @Autowired
    private RoomInfoMapper roomInfoMapper;

    /** 制剂 Mapper */
    @Autowired
    private PreparationMapper preparationMapper;

    /** 制剂工序模板 Mapper（门禁配置以模板当前配置为准，模板缺失时回退排产快照） */
    @Autowired
    private PreparationProcessTemplateMapper templateMapper;

    /** 计量单位 Mapper */
    @Autowired
    private UnitMapper unitMapper;

    /** 用户 Mapper */
    @Autowired
    private UserMapper userMapper;

    // endregion

    // region 门禁评估
    // ===================================
    // 门禁评估
    // ===================================

    /**
     * 评估工单下各工序的门禁状态
     * <p>
     * 返回每个工序顺序对应的门禁信息：
     * <ul>
     *   <li>受控工序自身所在行：未完成返回 NOT_COMPLETED；完成后返回请检/检验状态（完成后提醒）；</li>
     *   <li>受控工序之后的行：存在已完成但未检验合格的前序受控工序时返回阻断信息；
     *       前序受控工序已合格时返回 PASSED；前序受控工序尚未完成或无受控工序时返回 NOT_REQUIRED。</li>
     * </ul>
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 工序顺序 → 门禁状态
     */
    @Override
    public Map<Integer, InspectionGateDto> evaluateByStepOrder(Long workOrderId) {
        Map<Integer, InspectionGateDto> result = new LinkedHashMap<>();
        if (workOrderId == null) {
            return result;
        }
        List<WorkOrderProcessPlan> activePlans = planMapper.selectList(planQuery(workOrderId)).stream()
                .sorted(Comparator.comparing(WorkOrderProcessPlan::getStepOrder,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (activePlans.isEmpty()) {
            return result;
        }
        Map<Long, PreparationProcessTemplate> templates = loadTemplates(activePlans);
        List<WorkOrderProcessPlan> gatePlans = activePlans.stream()
                .filter(p -> isGateRequired(p, templates))
                .filter(p -> p.getStepOrder() != null)
                .toList();
        if (gatePlans.isEmpty()) {
            for (WorkOrderProcessPlan plan : activePlans) {
                if (plan.getStepOrder() != null) {
                    result.put(plan.getStepOrder(), notRequired());
                }
            }
            return result;
        }

        // 已完成工序集合（某工序全部执行行均已结束/完工锁定/PDA提交）
        Set<Integer> completedSteps = resolveCompletedSteps(workOrderId);
        GateContext context = loadGateContext(workOrderId, gatePlans);
        Map<Integer, GateEvaluation> gateStates = new LinkedHashMap<>();
        for (WorkOrderProcessPlan gatePlan : gatePlans) {
            boolean completed = completedSteps.contains(gatePlan.getStepOrder());
            gateStates.put(gatePlan.getStepOrder(), new GateEvaluation(
                    gatePlan, completed, evaluateGatePlan(gatePlan, completed, context)));
        }

        Set<Integer> targetSteps = activePlans.stream()
                .map(WorkOrderProcessPlan::getStepOrder)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (Integer targetStep : targetSteps) {
            // 仅严格前序的受控工序约束目标工序（受控工序自身不拦截自身）
            List<GateEvaluation> earlierGates = gateStates.entrySet().stream()
                    .filter(e -> e.getKey() < targetStep)
                    .sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue)
                    .toList();
            GateEvaluation blocking = earlierGates.stream()
                    .filter(g -> g.completed && !Boolean.TRUE.equals(g.dto.getPassed()))
                    .findFirst().orElse(null);
            if (blocking != null) {
                result.put(targetStep, downstreamBlocked(blocking));
                continue;
            }
            GateEvaluation ownGate = gateStates.get(targetStep);
            if (ownGate != null) {
                // 受控工序自身：展示完成后请检提醒（未完成时为 NOT_COMPLETED）
                result.put(targetStep, ownGate.dto);
                continue;
            }
            GateEvaluation passedGate = earlierGates.stream()
                    .filter(g -> g.completed && Boolean.TRUE.equals(g.dto.getPassed()))
                    .reduce((first, second) -> second).orElse(null);
            result.put(targetStep, passedGate != null ? downstreamPassed(passedGate) : notRequired());
        }
        return result;
    }

    /**
     * 评估指定工序的门禁状态（用于页面展示）
     *
     * @param workOrderId 工单ID
     * @param stepOrder   目标工序顺序
     * @return 门禁状态
     */
    @Override
    public InspectionGateDto evaluate(Long workOrderId, Integer stepOrder) {
        if (stepOrder == null) {
            return notRequired();
        }
        InspectionGateDto dto = evaluateByStepOrder(workOrderId).get(stepOrder);
        return dto == null ? notRequired() : dto;
    }

    /**
     * 评估指定受控工序自身（完成后）的请检/检验状态
     * <p>不受前序受控工序阻断影响，用于一键请检时校验该受控工序本身是否已完成、
     * 是否允许发起请检；多门禁场景下不会误用前序阻断状态。</p>
     *
     * @param workOrderId   工单ID
     * @param processTypeId 受控工序类型ID（可空）
     * @param stepOrder     受控工序顺序（可空）
     * @return 受控工序自身门禁状态；未配置门禁返回 NOT_REQUIRED
     */
    @Override
    public InspectionGateDto evaluateGateOwnStatus(Long workOrderId, Long processTypeId, Integer stepOrder) {
        WorkOrderProcessPlan gatePlan = findGatePlan(workOrderId, processTypeId, stepOrder);
        if (gatePlan == null) {
            return notRequired();
        }
        boolean completed = resolveCompletedSteps(workOrderId).contains(gatePlan.getStepOrder());
        GateContext context = loadGateContext(workOrderId, List.of(gatePlan));
        return evaluateGatePlan(gatePlan, completed, context);
    }

    /**
     * 断言指定工序已通过前置中间品请检门禁
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID
     * @param stepOrder     工序顺序
     */
    @Override
    public void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder) {
        assertPassed(workOrderId, processTypeId, stepOrder, null);
    }

    /**
     * 断言指定工序已通过前置中间品请检门禁（支持预览本次批量保存将完成的工序）
     * <p>
     * 仅校验严格前序的受控工序：若前序受控工序已完成（或本次保存将完成）且检验未合格，则抛出阻断异常。</p>
     *
     * @param workOrderId            工单ID
     * @param processTypeId          工序类型ID
     * @param stepOrder              工序顺序
     * @param previewCompletedSteps  本次保存将完成的工序顺序集合（可空，用于批量保存时把同批完成的受控工序计入判定）
     */
    @Override
    public void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder,
                             Set<Integer> previewCompletedSteps) {
        Integer resolvedStep = resolveStep(workOrderId, processTypeId, stepOrder);
        if (resolvedStep == null) {
            return;
        }
        InspectionGateDto gate = evaluateBlocking(workOrderId, resolvedStep, previewCompletedSteps);
        if (Boolean.TRUE.equals(gate.getRequired()) && !Boolean.TRUE.equals(gate.getPassed())) {
            throw new IllegalArgumentException(gate.getMessage());
        }
    }

    // endregion

    // region 受控工序定位与请检单组装
    // ===================================
    // 受控工序定位与请检单组装
    // ===================================

    /**
     * 查询工单的全部受控工序计划（按工序顺序升序）
     *
     * @param workOrderId 工单ID
     * @return 受控工序计划列表
     */
    @Override
    public List<WorkOrderProcessPlan> listGatePlans(Long workOrderId) {
        if (workOrderId == null) {
            return List.of();
        }
        List<WorkOrderProcessPlan> plans = planMapper.selectList(planQuery(workOrderId));
        Map<Long, PreparationProcessTemplate> templates = loadTemplates(plans);
        return plans.stream()
                .filter(p -> isGateRequired(p, templates))
                .filter(p -> p.getStepOrder() != null)
                .sorted(Comparator.comparing(WorkOrderProcessPlan::getStepOrder,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * 定位指定工序对应的受控工序计划
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID
     * @param stepOrder     工序顺序
     * @return 受控工序计划；未配置门禁或未匹配返回 null
     */
    @Override
    public WorkOrderProcessPlan findGatePlan(Long workOrderId, Long processTypeId, Integer stepOrder) {
        List<WorkOrderProcessPlan> gatePlans = listGatePlans(workOrderId);
        if (gatePlans.isEmpty()) {
            return null;
        }
        if (stepOrder != null) {
            WorkOrderProcessPlan byStep = gatePlans.stream()
                    .filter(p -> Objects.equals(stepOrder, p.getStepOrder()))
                    .filter(p -> processTypeId == null || Objects.equals(processTypeId, p.getProcessTypeId()))
                    .findFirst().orElse(null);
            if (byStep != null) {
                return byStep;
            }
        }
        if (processTypeId != null) {
            return gatePlans.stream()
                    .filter(p -> Objects.equals(processTypeId, p.getProcessTypeId()))
                    .findFirst().orElse(null);
        }
        return null;
    }

    /**
     * 按工序引用或工序名称匹配受控工序计划
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID
     * @param stepOrder     工序顺序
     * @param processName   工序名称
     * @return 受控工序计划；未匹配返回 null
     */
    @Override
    public WorkOrderProcessPlan matchGatePlan(Long workOrderId, Long processTypeId,
                                              Integer stepOrder, String processName) {
        WorkOrderProcessPlan plan = findGatePlan(workOrderId, processTypeId, stepOrder);
        if (plan != null || !StringUtils.hasText(processName)) {
            return plan;
        }
        for (WorkOrderProcessPlan gatePlan : listGatePlans(workOrderId)) {
            if (gatePlan.getProcessTypeId() == null) {
                continue;
            }
            ProcessType processType = processTypeMapper.selectById(gatePlan.getProcessTypeId());
            if (processType != null && processName.equals(processType.getProcessName())) {
                return gatePlan;
            }
        }
        return null;
    }

    /**
     * 组装中间品门禁请检单（未保存）
     *
     * @param order 工单
     * @param plan  受控工序计划（已完成尚需请检的工序 A）
     * @return 请检单实体
     */
    @Override
    public InspectionRequest buildGateInspectionRequest(WorkOrder order, WorkOrderProcessPlan plan) {
        if (order == null || plan == null) {
            throw new IllegalArgumentException("工单或受控工序计划不能为空");
        }
        ProcessType processType = plan.getProcessTypeId() == null ? null
                : processTypeMapper.selectById(plan.getProcessTypeId());
        String processName = processType == null ? null : processType.getProcessName();

        InspectionRequest request = new InspectionRequest();
        request.setWorkOrderId(order.getWorkOrderId());
        request.setWorkOrderCode(order.getWorkOrderCode());
        request.setPreparationCode(order.getPreparationCode());
        request.setPreparationName(order.getPreparationName());
        if (order.getPreparationId() != null) {
            Preparation preparation = preparationMapper.selectById(order.getPreparationId());
            if (preparation != null) {
                request.setSpec(preparation.getSpec());
                if (!StringUtils.hasText(request.getPreparationCode())) {
                    request.setPreparationCode(preparation.getPreparationCode());
                }
                if (!StringUtils.hasText(request.getPreparationName())) {
                    request.setPreparationName(preparation.getPreparationName());
                }
            }
        }
        request.setBatchNumber(order.getBatchNumber());
        // 受控工序关联字段与门禁标记
        request.setProcessTypeId(plan.getProcessTypeId());
        request.setStepOrder(plan.getStepOrder());
        request.setGateFlag(1);
        request.setItemCategory(ITEM_CATEGORY_INTERMEDIATE);
        request.setInspectionItemName(StringUtils.hasText(order.getPreparationName())
                ? order.getPreparationName() : request.getPreparationName());
        request.setProcessName(processName);
        request.setConfigQuantity(formatConfigQuantity(order, plan));
        request.setRequestDepartment(resolveDepartment(plan));
        request.setRequester(resolveRequesterName());
        request.setRequestTime(LocalDateTime.now());
        request.setInspectionItems(resolveInspectionItems(plan));
        request.setRemark("工序【" + (StringUtils.hasText(processName) ? processName
                : String.valueOf(plan.getStepOrder())) + "】完成后中间品请检（系统自动生成）");
        return request;
    }

    // endregion

    // region 内部辅助
    // ===================================
    // 内部辅助
    // ===================================

    /**
     * 评估单个受控工序自身的请检/检验状态（完成后提醒）
     *
     * @param gatePlan  受控工序计划
     * @param completed  受控工序是否已完成
     * @param context    工单门禁上下文
     * @return 门禁状态
     */
    private InspectionGateDto evaluateGatePlan(WorkOrderProcessPlan gatePlan, boolean completed,
                                               GateContext context) {
        String processName = context.processNames.get(gatePlan.getProcessTypeId());
        if (!StringUtils.hasText(processName)) {
            processName = processLabel(gatePlan);
        }
        InspectionGateDto dto = new InspectionGateDto();
        dto.setProcessTypeId(gatePlan.getProcessTypeId());
        dto.setProcessName(processName);
        dto.setStepOrder(gatePlan.getStepOrder());
        if (!completed) {
            // 受控工序尚未完成：暂不提醒、不阻断
            dto.setRequired(false);
            dto.setPassed(true);
            dto.setRequestable(false);
            dto.setStatus(GATE_NOT_COMPLETED);
            dto.setMessage("工序【" + processName + "】完成后需发起中间品请检");
            return dto;
        }
        dto.setRequired(true);
        dto.setPassed(false);
        dto.setRequestable(false);

        InspectionTask task = matchTask(gatePlan, processName, context);
        if (task == null) {
            dto.setStatus(GATE_NOT_REQUESTED);
            dto.setRequestable(true);
            dto.setMessage("工序【" + processName + "】已完成，请发起中间品请检");
            return dto;
        }
        dto.setTaskId(task.getId());
        dto.setTaskCode(task.getTaskCode());
        dto.setRequestId(task.getRequestRefId());
        InspectionRequest request = task.getRequestRefId() == null
                ? null : context.requests.get(task.getRequestRefId());
        if (request != null) {
            dto.setRequestCode(request.getInspectionCode());
        }
        InspectionRecord record = resolveInspectionRecord(task, request, context);
        String conclusion = record == null ? null : record.getConclusion();
        if (record != null) {
            dto.setInspectionCode(record.getInspectionCode());
            dto.setConclusion(conclusion);
        }

        if (CONCLUSION_PASSED.equals(conclusion)) {
            dto.setStatus(GATE_PASSED);
            dto.setPassed(true);
            dto.setMessage("工序【" + processName + "】中间品检验合格"
                    + (record != null && StringUtils.hasText(record.getInspectionCode())
                    ? "（检验记录 " + record.getInspectionCode() + "）" : ""));
        } else if (CONCLUSION_FAILED.equals(conclusion)) {
            dto.setStatus(GATE_FAILED);
            dto.setRequestable(true);
            dto.setMessage("工序【" + processName + "】中间品检验不合格"
                    + (record != null && StringUtils.hasText(record.getInspectionCode())
                    ? "（检验记录 " + record.getInspectionCode() + "）" : "")
                    + "，请处理后重新请检");
        } else {
            dto.setStatus(GATE_TESTING);
            dto.setMessage("工序【" + processName + "】中间品检验中"
                    + (dto.getRequestCode() != null ? "（请检单 " + dto.getRequestCode() + "）" : "")
                    + "，请等待检验合格");
        }
        return dto;
    }

    /**
     * 将已完成但未合格的前序受控工序转换为下游工序的阻断提示
     *
     * @param gate 前序受控工序评估结果（已完成且未放行）
     * @return 下游工序门禁信息
     */
    private InspectionGateDto downstreamBlocked(GateEvaluation gate) {
        InspectionGateDto dto = copyGate(gate.dto);
        dto.setRequired(true);
        dto.setPassed(false);
        String name = gate.dto.getProcessName();
        String message;
        if (GATE_NOT_REQUESTED.equals(gate.dto.getStatus())) {
            message = "前置工序【" + name + "】已完成，需发起中间品请检并检验合格后方可执行本工序";
        } else if (GATE_TESTING.equals(gate.dto.getStatus())) {
            message = "前置工序【" + name + "】中间品检验中"
                    + (StringUtils.hasText(gate.dto.getRequestCode())
                    ? "（请检单 " + gate.dto.getRequestCode() + "）" : "")
                    + "，检验合格后方可执行本工序";
        } else if (GATE_FAILED.equals(gate.dto.getStatus())) {
            message = "前置工序【" + name + "】中间品检验不合格"
                    + (StringUtils.hasText(gate.dto.getInspectionCode())
                    ? "（检验记录 " + gate.dto.getInspectionCode() + "）" : "")
                    + "，请处理后重新请检，检验合格后方可执行本工序";
        } else {
            message = "前置工序【" + name + "】中间品检验未合格，暂不可执行本工序";
        }
        dto.setMessage(message);
        return dto;
    }

    /**
     * 将已合格的前序受控工序转换为下游工序的放行提示
     *
     * @param gate 前序受控工序评估结果（已合格）
     * @return 下游工序门禁信息
     */
    private InspectionGateDto downstreamPassed(GateEvaluation gate) {
        InspectionGateDto dto = copyGate(gate.dto);
        dto.setRequired(true);
        dto.setPassed(true);
        dto.setRequestable(false);
        dto.setMessage("前置工序【" + gate.dto.getProcessName() + "】中间品检验合格"
                + (StringUtils.hasText(gate.dto.getInspectionCode())
                ? "（检验记录 " + gate.dto.getInspectionCode() + "）" : ""));
        return dto;
    }

    /**
     * 评估目标工序是否被前序受控工序阻断（用于执行写入校验）
     *
     * @param workOrderId           工单ID
     * @param targetStep            目标工序顺序
     * @param previewCompletedSteps 本次保存将完成的工序顺序集合（可空）
     * @return 阻断门禁信息；未阻断返回 NOT_REQUIRED
     */
    private InspectionGateDto evaluateBlocking(Long workOrderId, Integer targetStep,
                                               Set<Integer> previewCompletedSteps) {
        if (workOrderId == null || targetStep == null) {
            return notRequired();
        }
        List<WorkOrderProcessPlan> earlierGatePlans = listGatePlans(workOrderId).stream()
                .filter(p -> p.getStepOrder() < targetStep)
                .toList();
        if (earlierGatePlans.isEmpty()) {
            return notRequired();
        }
        Set<Integer> completedSteps = resolveCompletedSteps(workOrderId);
        if (!CollectionUtils.isEmpty(previewCompletedSteps)) {
            completedSteps.addAll(previewCompletedSteps);
        }
        GateContext context = loadGateContext(workOrderId, earlierGatePlans);
        for (WorkOrderProcessPlan gatePlan : earlierGatePlans) {
            if (!completedSteps.contains(gatePlan.getStepOrder())) {
                // 前序受控工序尚未完成：不构成中间检验门禁阻断（工序先后由时间校验负责）
                continue;
            }
            GateEvaluation eval = new GateEvaluation(gatePlan, true,
                    evaluateGatePlan(gatePlan, true, context));
            if (!Boolean.TRUE.equals(eval.dto.getPassed())) {
                return downstreamBlocked(eval);
            }
        }
        return notRequired();
    }

    /**
     * 解析校验目标工序顺序（工序顺序为空时按工序类型兜底定位）
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID
     * @param stepOrder     工序顺序
     * @return 工序顺序；无法解析返回 null
     */
    private Integer resolveStep(Long workOrderId, Long processTypeId, Integer stepOrder) {
        if (stepOrder != null) {
            return stepOrder;
        }
        if (workOrderId == null || processTypeId == null) {
            return null;
        }
        return planMapper.selectList(planQuery(workOrderId)).stream()
                .filter(p -> Objects.equals(processTypeId, p.getProcessTypeId()))
                .map(WorkOrderProcessPlan::getStepOrder)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    /**
     * 计算工单已完成的工序集合
     * <p>某工序存在执行记录且全部执行行已结束（填写结束时间、完工锁定或 PDA 提交）才视为该工序已完成。</p>
     *
     * @param workOrderId 工单ID
     * @return 已完成的工序顺序集合
     */
    private Set<Integer> resolveCompletedSteps(Long workOrderId) {
        List<WorkOrderProcessExecution> executions = executionMapper.selectList(
                new QueryWrapper<WorkOrderProcessExecution>().eq("work_order_id", workOrderId));
        if (CollectionUtils.isEmpty(executions)) {
            return new HashSet<>();
        }
        Map<Integer, List<WorkOrderProcessExecution>> byStep = executions.stream()
                .filter(e -> e.getStepOrder() != null)
                .collect(Collectors.groupingBy(WorkOrderProcessExecution::getStepOrder));
        Set<Integer> completed = new HashSet<>();
        byStep.forEach((step, rows) -> {
            if (!rows.isEmpty() && rows.stream().allMatch(this::isExecutionCompleted)) {
                completed.add(step);
            }
        });
        return completed;
    }

    /**
     * 执行行是否已完成
     *
     * @param execution 执行记录
     * @return 已结束/完工锁定/PDA 提交视为已完成
     */
    private boolean isExecutionCompleted(WorkOrderProcessExecution execution) {
        return execution.getEndTime() != null
                || Integer.valueOf(1).equals(execution.getLocked())
                || Integer.valueOf(1).equals(execution.getPdaSubmitted());
    }

    /**
     * 匹配受控工序对应的最近一次有效中间产品检验任务
     * <p>优先按工序顺序/工序类型匹配；历史请检单未记录工序引用时，
     * 按请检单填写的工序名称与受控工序名称匹配兜底。</p>
     *
     * @param gatePlan    受控工序计划
     * @param processName 受控工序名称
     * @param context     工单门禁上下文
     * @return 命中的检验任务，未请检返回 null
     */
    private InspectionTask matchTask(WorkOrderProcessPlan gatePlan, String processName, GateContext context) {
        InspectionTask matched = context.tasks.stream()
                .filter(t -> Objects.equals(gatePlan.getStepOrder(), t.getStepOrder()))
                .filter(t -> t.getProcessTypeId() == null
                        || Objects.equals(t.getProcessTypeId(), gatePlan.getProcessTypeId()))
                .findFirst().orElse(null);
        if (matched != null) {
            return matched;
        }
        if (!StringUtils.hasText(processName)) {
            return null;
        }
        return context.tasks.stream()
                .filter(t -> t.getStepOrder() == null)
                .filter(t -> {
                    InspectionRequest request = t.getRequestRefId() == null
                            ? null : context.requests.get(t.getRequestRefId());
                    return request != null && processName.equals(request.getProcessName());
                })
                .findFirst().orElse(null);
    }

    /**
     * 解析检验任务对应的检验记录
     * <p>优先任务直接关联的检验记录；未关联时按请检编号兜底匹配检验记录页直接录入的记录。</p>
     *
     * @param task    检验任务
     * @param request 请检单（可空）
     * @param context 工单门禁上下文
     * @return 检验记录，无结论返回 null
     */
    private InspectionRecord resolveInspectionRecord(InspectionTask task, InspectionRequest request,
                                                     GateContext context) {
        if (task.getInspectionRefId() != null) {
            InspectionRecord record = context.recordsById.get(task.getInspectionRefId());
            if (record != null) {
                return record;
            }
        }
        if (request != null && StringUtils.hasText(request.getInspectionCode())) {
            return context.recordByRequestCode.get(request.getInspectionCode());
        }
        return null;
    }

    /**
     * 批量加载工单的中间产品检验任务、请检单与检验记录
     *
     * @param workOrderId 工单ID
     * @param gatePlans   受控工序计划（用于补齐工序名称）
     * @return 门禁上下文
     */
    private GateContext loadGateContext(Long workOrderId, List<WorkOrderProcessPlan> gatePlans) {
        GateContext context = new GateContext();
        // 1. 工序名称
        Set<Long> processTypeIds = gatePlans.stream()
                .map(WorkOrderProcessPlan::getProcessTypeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!processTypeIds.isEmpty()) {
            for (ProcessType processType : processTypeMapper.selectBatchIds(processTypeIds)) {
                context.processNames.put(processType.getProcessId().longValue(), processType.getProcessName());
            }
        }
        // 2. 中间产品检验任务（排除已作废，按ID倒序便于取最新一次）
        context.tasks = taskMapper.selectList(new QueryWrapper<InspectionTask>()
                .eq("work_order_id", workOrderId)
                .eq("item_category", ITEM_CATEGORY_INTERMEDIATE)
                .ne("task_status", TASK_STATUS_CANCELLED)
                .orderByDesc("id"));
        if (CollectionUtils.isEmpty(context.tasks)) {
            return context;
        }
        // 3. 请检单
        Set<Long> requestIds = context.tasks.stream()
                .map(InspectionTask::getRequestRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!requestIds.isEmpty()) {
            requestMapper.selectBatchIds(requestIds)
                    .forEach(r -> context.requests.put(r.getId(), r));
        }
        // 4. 检验记录（任务直接关联）
        Set<Long> recordIds = context.tasks.stream()
                .map(InspectionTask::getInspectionRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!recordIds.isEmpty()) {
            recordMapper.selectBatchIds(recordIds)
                    .forEach(r -> context.recordsById.put(r.getId(), r));
        }
        // 5. 检验记录兜底：按请检编号匹配（检验记录页直接录入）
        Set<String> requestCodes = context.requests.values().stream()
                .map(InspectionRequest::getInspectionCode)
                .filter(StringUtils::hasText)
                .collect(Collectors.toSet());
        if (!requestCodes.isEmpty()) {
            List<InspectionRecord> fallbackRecords = recordMapper.selectList(
                    new QueryWrapper<InspectionRecord>()
                            .in("related_inspection_request_code", requestCodes)
                            .orderByDesc("id"));
            for (InspectionRecord record : fallbackRecords) {
                context.recordByRequestCode.putIfAbsent(record.getRelatedInspectionRequestCode(), record);
            }
        }
        return context;
    }

    /**
     * 构造无需门禁的结果
     *
     * @return 无需门禁的门禁信息
     */
    private InspectionGateDto notRequired() {
        return InspectionGateDto.notRequired();
    }

    /**
     * 复制门禁结果
     *
     * @param source 单工序门禁结果
     * @return 复制后的门禁信息
     */
    private InspectionGateDto copyGate(InspectionGateDto source) {
        InspectionGateDto dto = new InspectionGateDto();
        dto.setRequired(source.getRequired());
        dto.setPassed(source.getPassed());
        dto.setRequestable(source.getRequestable());
        dto.setStatus(source.getStatus());
        dto.setMessage(source.getMessage());
        dto.setProcessTypeId(source.getProcessTypeId());
        dto.setProcessName(source.getProcessName());
        dto.setStepOrder(source.getStepOrder());
        dto.setTaskId(source.getTaskId());
        dto.setTaskCode(source.getTaskCode());
        dto.setRequestId(source.getRequestId());
        dto.setRequestCode(source.getRequestCode());
        dto.setInspectionCode(source.getInspectionCode());
        dto.setConclusion(source.getConclusion());
        return dto;
    }

    /**
     * 工序名称兜底文案
     *
     * @param plan 工序计划
     * @return 工序名称
     */
    private String processLabel(WorkOrderProcessPlan plan) {
        return plan.getStepOrder() == null ? "未知工序" : "第" + plan.getStepOrder() + "道工序";
    }

    /**
     * 组装配置量文案（计划数量 + 单位符号）
     *
     * @param order 工单
     * @param plan  工序计划
     * @return 配置量
     */
    private String formatConfigQuantity(WorkOrder order, WorkOrderProcessPlan plan) {
        BigDecimal qty = plan.getPlanQty() != null ? plan.getPlanQty() : order.getBatchQty();
        if (qty == null) {
            return "";
        }
        String text = qty.stripTrailingZeros().toPlainString();
        Unit unit = plan.getUnitId() == null ? null : unitMapper.selectById(plan.getUnitId());
        if (unit != null && StringUtils.hasText(unit.getSymbol())) {
            text += unit.getSymbol();
        }
        return text;
    }

    /**
     * 请检部门：取受控工序计划配置室名称，未配置时兜底
     *
     * @param plan 受控工序计划
     * @return 请检部门名称
     */
    private String resolveDepartment(WorkOrderProcessPlan plan) {
        if (plan.getRoomId() != null) {
            RoomInfo room = roomInfoMapper.selectById(plan.getRoomId());
            if (room != null && StringUtils.hasText(room.getRoomName())) {
                return room.getRoomName();
            }
        }
        return "生产车间";
    }

    /**
     * 当前登录用户名称（请检人），未登录时兜底「系统」
     *
     * @return 请检人姓名
     */
    private String resolveRequesterName() {
        Long userId = EntityUtils.getCurrentUserId();
        if (userId != null) {
            User user = userMapper.selectById(userId);
            if (user != null && StringUtils.hasText(user.getUserName())) {
                return user.getUserName();
            }
        }
        return "系统";
    }

    /**
     * 批量加载排产计划引用的制剂工序模板
     *
     * @param plans 排产计划列表
     * @return 模板ID → 工序模板
     */
    private Map<Long, PreparationProcessTemplate> loadTemplates(List<WorkOrderProcessPlan> plans) {
        Set<Long> templateIds = plans.stream()
                .map(WorkOrderProcessPlan::getTemplateId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (templateIds.isEmpty()) {
            return Map.of();
        }
        return templateMapper.selectBatchIds(templateIds).stream()
                .collect(Collectors.toMap(PreparationProcessTemplate::getTemplateId,
                        t -> t, (a, b) -> a));
    }

    /**
     * 判断排产计划对应工序是否配置了中间品请检门禁
     * <p>优先取制剂工序模板当前配置（模板修改后对在建工单立即生效）；模板缺失时回退排产快照。</p>
     *
     * @param plan      排产计划
     * @param templates 模板ID → 工序模板
     * @return 是否需要中间品请检
     */
    private boolean isGateRequired(WorkOrderProcessPlan plan,
                                   Map<Long, PreparationProcessTemplate> templates) {
        if (plan.getTemplateId() != null) {
            PreparationProcessTemplate template = templates.get(plan.getTemplateId());
            if (template != null) {
                return Integer.valueOf(1).equals(template.getRequireIntermediateInspection());
            }
        }
        return Integer.valueOf(1).equals(plan.getRequireIntermediateInspection());
    }

    /**
     * 解析中间品请检默认检验项目（模板优先，回退排产快照，再兜底）
     *
     * @param plan 排产计划
     * @return 检验项目
     */
    private String resolveInspectionItems(WorkOrderProcessPlan plan) {
        String items = null;
        if (plan.getTemplateId() != null) {
            PreparationProcessTemplate template = templateMapper.selectById(plan.getTemplateId());
            if (template != null) {
                items = template.getIntermediateInspectionItems();
            }
        }
        if (!StringUtils.hasText(items)) {
            items = plan.getIntermediateInspectionItems();
        }
        return StringUtils.hasText(items) ? items : DEFAULT_INSPECTION_ITEMS;
    }

    /**
     * 构造工单排产计划查询条件
     *
     * @param workOrderId 工单ID
     * @return 查询条件
     */
    private QueryWrapper<WorkOrderProcessPlan> planQuery(Long workOrderId) {
        return new QueryWrapper<WorkOrderProcessPlan>()
                .eq("work_order_id", workOrderId)
                .orderByAsc("step_order");
    }

    /**
     * 受控工序评估结果（含完成状态与门禁信息）
     */
    private static class GateEvaluation {
        /** 受控工序计划 */
        private final WorkOrderProcessPlan plan;
        /** 受控工序是否已完成 */
        private final boolean completed;
        /** 受控工序自身门禁信息 */
        private final InspectionGateDto dto;

        private GateEvaluation(WorkOrderProcessPlan plan, boolean completed, InspectionGateDto dto) {
            this.plan = plan;
            this.completed = completed;
            this.dto = dto;
        }
    }

    /**
     * 工单门禁上下文（一次查询批量加载，避免逐工序查询）
     */
    private static class GateContext {
        /** 工序类型ID → 工序名称 */
        private final Map<Long, String> processNames = new HashMap<>();
        /** 中间产品检验任务（按ID倒序） */
        private List<InspectionTask> tasks = List.of();
        /** 请检单ID → 请检单 */
        private final Map<Long, InspectionRequest> requests = new HashMap<>();
        /** 检验记录ID → 检验记录 */
        private final Map<Long, InspectionRecord> recordsById = new HashMap<>();
        /** 请检编号 → 检验记录（兜底匹配） */
        private final Map<String, InspectionRecord> recordByRequestCode = new HashMap<>();
    }

    // endregion
}
