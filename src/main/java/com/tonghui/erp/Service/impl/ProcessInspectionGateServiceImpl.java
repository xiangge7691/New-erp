package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.ProcessType;
import com.tonghui.erp.Data.Entity.RoomInfo;
import com.tonghui.erp.Data.Entity.Unit;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;
import com.tonghui.erp.Data.mapper.InspectionRecordMapper;
import com.tonghui.erp.Data.mapper.InspectionRequestMapper;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.RoomInfoMapper;
import com.tonghui.erp.Data.mapper.UnitMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生产工序中间品请检门禁服务实现
 * <p>
 * 门禁口径：
 * <ul>
 *   <li>受控工序：工单排产计划中 require_intermediate_inspection=1 且非草稿的工序；</li>
 *   <li>放行条件：最近一次未作废的中间产品检验任务（按任务 inspection_ref_id 指向的检验记录结论，
 *       或按请检编号兜底匹配的检验记录）结论为「合格」；</li>
 *   <li>阻断范围：目标工序及其之前存在未放行的受控工序时，该目标工序不可执行。</li>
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

    /** 排产状态：草稿（草稿排产不参与实际生产，不触发门禁） */
    private static final String PLAN_STATUS_DRAFT = "草稿";

    /** 门禁状态：无需门禁 */
    public static final String GATE_NOT_REQUIRED = "NOT_REQUIRED";

    /** 门禁状态：未请检 */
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
        List<WorkOrderProcessPlan> plans = planMapper.selectList(
                planQuery(workOrderId));
        List<WorkOrderProcessPlan> activePlans = plans.stream()
                .filter(p -> !PLAN_STATUS_DRAFT.equals(p.getStatus()))
                .sorted(Comparator.comparing(WorkOrderProcessPlan::getStepOrder,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (activePlans.isEmpty()) {
            return result;
        }
        List<WorkOrderProcessPlan> gatePlans = activePlans.stream()
                .filter(p -> Integer.valueOf(1).equals(p.getRequireIntermediateInspection()))
                .toList();

        // 无受控工序：所有工序均为无需门禁
        if (gatePlans.isEmpty()) {
            for (WorkOrderProcessPlan plan : activePlans) {
                if (plan.getStepOrder() != null) {
                    result.put(plan.getStepOrder(), notRequired());
                }
            }
            return result;
        }

        // 批量加载该工单的中间产品检验任务及其请检单、检验记录
        GateContext context = loadGateContext(workOrderId, gatePlans);
        Map<Integer, InspectionGateDto> gateResults = new LinkedHashMap<>();
        for (WorkOrderProcessPlan gatePlan : gatePlans) {
            InspectionGateDto dto = evaluateGatePlan(gatePlan, context);
            gateResults.put(gatePlan.getStepOrder(), dto);
        }

        // 以工单所有工序顺序（含受控工序）为评估目标，汇总其之前（含自身）的受控工序
        Set<Integer> targetSteps = activePlans.stream()
                .map(WorkOrderProcessPlan::getStepOrder)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        for (Integer targetStep : targetSteps) {
            List<InspectionGateDto> prefix = gateResults.entrySet().stream()
                    .filter(e -> e.getKey() != null && e.getKey() <= targetStep)
                    .sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue)
                    .toList();
            if (prefix.isEmpty()) {
                result.put(targetStep, notRequired());
                continue;
            }
            InspectionGateDto blocking = prefix.stream()
                    .filter(g -> !Boolean.TRUE.equals(g.getPassed()))
                    .findFirst().orElse(null);
            if (blocking != null) {
                result.put(targetStep, copyGate(blocking, true, false));
            } else {
                // 全部受控工序均已合格：取最近一道受控工序的结果用于提示
                InspectionGateDto latest = prefix.get(prefix.size() - 1);
                result.put(targetStep, copyGate(latest, true, true));
            }
        }
        return result;
    }

    /**
     * 评估指定工序执行前的门禁状态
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
     * 断言指定工序已通过中间品门禁
     *
     * @param workOrderId   工单ID
     * @param processTypeId 工序类型ID
     * @param stepOrder     工序顺序
     */
    @Override
    public void assertPassed(Long workOrderId, Long processTypeId, Integer stepOrder) {
        Integer resolvedStep = stepOrder;
        if (resolvedStep == null && workOrderId != null && processTypeId != null) {
            resolvedStep = planMapper.selectList(planQuery(workOrderId)).stream()
                    .filter(p -> !PLAN_STATUS_DRAFT.equals(p.getStatus()))
                    .filter(p -> Objects.equals(processTypeId, p.getProcessTypeId()))
                    .map(WorkOrderProcessPlan::getStepOrder)
                    .filter(Objects::nonNull)
                    .findFirst().orElse(null);
        }
        if (resolvedStep == null) {
            return;
        }
        InspectionGateDto gate = evaluate(workOrderId, resolvedStep);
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
     * 查询工单的全部受控工序计划（不含草稿，按工序顺序升序）
     *
     * @param workOrderId 工单ID
     * @return 受控工序计划列表
     */
    @Override
    public List<WorkOrderProcessPlan> listGatePlans(Long workOrderId) {
        if (workOrderId == null) {
            return List.of();
        }
        return planMapper.selectList(planQuery(workOrderId)).stream()
                .filter(p -> !PLAN_STATUS_DRAFT.equals(p.getStatus()))
                .filter(p -> Integer.valueOf(1).equals(p.getRequireIntermediateInspection()))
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
     * @param plan  受控工序计划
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
        request.setInspectionItems(StringUtils.hasText(plan.getIntermediateInspectionItems())
                ? plan.getIntermediateInspectionItems() : DEFAULT_INSPECTION_ITEMS);
        request.setRemark("工序【" + (StringUtils.hasText(processName) ? processName
                : String.valueOf(plan.getStepOrder())) + "】前中间品请检（系统自动生成）");
        return request;
    }

    // endregion

    // region 内部辅助
    // ===================================
    // 内部辅助
    // ===================================

    /**
     * 评估单个受控工序的请检/检验状态
     *
     * @param gatePlan 受控工序计划
     * @param context  工单门禁上下文
     * @return 门禁状态
     */
    private InspectionGateDto evaluateGatePlan(WorkOrderProcessPlan gatePlan, GateContext context) {
        String processName = context.processNames.get(gatePlan.getProcessTypeId());
        if (!StringUtils.hasText(processName)) {
            processName = processLabel(gatePlan);
        }
        InspectionTask task = matchTask(gatePlan, processName, context);

        InspectionGateDto dto = new InspectionGateDto();
        dto.setRequired(true);
        dto.setPassed(false);
        dto.setProcessTypeId(gatePlan.getProcessTypeId());
        dto.setProcessName(processName);
        dto.setStepOrder(gatePlan.getStepOrder());
        if (task == null) {
            dto.setStatus(GATE_NOT_REQUESTED);
            dto.setMessage("工序【" + processName + "】执行前需完成中间品请检（尚未请检）");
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
            dto.setMessage("工序【" + processName + "】中间品检验不合格"
                    + (record != null && StringUtils.hasText(record.getInspectionCode())
                    ? "（检验记录 " + record.getInspectionCode() + "）" : "")
                    + "，请处理后重新请检");
        } else {
            dto.setStatus(GATE_TESTING);
            dto.setMessage("工序【" + processName + "】执行前需完成中间品请检，当前检验中"
                    + (dto.getRequestCode() != null ? "（请检单 " + dto.getRequestCode() + "）" : ""));
        }
        return dto;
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
        InspectionGateDto dto = new InspectionGateDto();
        dto.setRequired(false);
        dto.setPassed(true);
        dto.setStatus(GATE_NOT_REQUIRED);
        return dto;
    }

    /**
     * 复制门禁结果并覆盖聚合字段
     *
     * @param source  单工序门禁结果
     * @param required 是否需要门禁
     * @param passed   是否放行
     * @return 复制后的门禁信息
     */
    private InspectionGateDto copyGate(InspectionGateDto source, boolean required, boolean passed) {
        InspectionGateDto dto = new InspectionGateDto();
        dto.setRequired(required);
        dto.setPassed(passed);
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

    // endregion
}
