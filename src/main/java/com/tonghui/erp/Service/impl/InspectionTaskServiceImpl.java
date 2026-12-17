package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Dto.BusinessFile.BusinessFileDto;
import com.tonghui.erp.Common.Dto.BusinessFile.BusinessFileSyncDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Quality.DestructionRecordDetailSaveDto;
import com.tonghui.erp.Common.Dto.Quality.DestructionRecordSaveDto;
import com.tonghui.erp.Common.Dto.QualityPages.InspectionTaskDtos;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Common.utils.InspectionItemCategoryPolicy;
import com.tonghui.erp.Data.Entity.DestructionRecord;
import com.tonghui.erp.Data.Entity.InspectionPlan;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.InspectionTaskStep;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.RetainedSample;
import com.tonghui.erp.Data.Entity.SamplingRecord;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.InspectionTaskStepMapper;
import com.tonghui.erp.Data.mapper.ProductionPlanMapper;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import com.tonghui.erp.Service.BusinessFileService;
import com.tonghui.erp.Service.DestructionRecordService;
import com.tonghui.erp.Service.InspectionPlanService;
import com.tonghui.erp.Service.InspectionRecordService;
import com.tonghui.erp.Service.InspectionRequestService;
import com.tonghui.erp.Service.InspectionTaskService;
import com.tonghui.erp.Service.PreparationService;
import com.tonghui.erp.Service.RetainedSampleService;
import com.tonghui.erp.Service.SamplingRecordService;
import com.tonghui.erp.Service.WorkOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 检验任务服务实现
 * <p>
 * 六步流程：REQUEST → PLAN → SAMPLING → INSPECTION → RETENTION → DESTRUCTION(非必须) → DONE。
 * 每个环节办理完成后默认按固定顺序进入下一环节；前端可通过请求中的 nextStep 指定目标环节，
 * 后端不再根据 retentionRequired / destructionRequired 自动跳过留样或销毁。
 * 任务只保存流程索引，具体单据仍写入原有业务表，保证与现有检验页面兼容。
 * </p>
 */
@Service
public class InspectionTaskServiceImpl extends ServiceImpl<InspectionTaskMapper, InspectionTask>
        implements InspectionTaskService {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /** 日志记录器 */
    private static final Logger log = LoggerFactory.getLogger(InspectionTaskServiceImpl.class);

    private static final String STEP_PLAN = "PLAN";
    private static final String STEP_REQUEST = "REQUEST";
    private static final String STEP_SAMPLING = "SAMPLING";
    private static final String STEP_RETENTION = "RETENTION";
    private static final String STEP_INSPECTION = "INSPECTION";
    private static final String STEP_DESTRUCTION = "DESTRUCTION";
    private static final String STEP_DONE = "DONE";

    private static final String STATUS_WAIT = "待开始";
    private static final String STATUS_RUN = "进行中";
    private static final String STATUS_DONE = "已完成";
    private static final String STATUS_CANCELLED = "已作废";
    private static final String STATUS_ARCHIVED = "已归档";

    private static final String STEP_STATUS_WAIT = "待办理";
    private static final String STEP_STATUS_RUN = "进行中";
    private static final String STEP_STATUS_DONE = "已完成";
    private static final String STEP_STATUS_SKIP = "已跳过";

    private static final List<String> STEP_ORDER = List.of(
            STEP_REQUEST, STEP_PLAN, STEP_SAMPLING, STEP_INSPECTION, STEP_RETENTION, STEP_DESTRUCTION
    );

    /**
     * 检验中阶段：已进入取样及后续环节，但尚未全部办结
     * <p>看板口径：待办 = 其余（请检/检验计划），已完成 = DONE。</p>
     */
    private static final Set<String> INSPECTING_STEPS = Set.of(
            STEP_SAMPLING, STEP_INSPECTION, STEP_RETENTION, STEP_DESTRUCTION);

    private static final Map<String, String> STEP_NAMES = Map.of(
            STEP_REQUEST, "请检",
            STEP_PLAN, "检验计划",
            STEP_SAMPLING, "取样",
            STEP_INSPECTION, "检验记录",
            STEP_RETENTION, "留样",
            STEP_DESTRUCTION, "销毁"
    );

    private static final Map<String, String> STEP_BIZ_TYPES = Map.of(
            STEP_PLAN, "INSPECTION_PLAN",
            STEP_REQUEST, "INSPECTION_REQUEST",
            STEP_SAMPLING, "SAMPLING_RECORD",
            STEP_RETENTION, "RETAINED_SAMPLE",
            STEP_INSPECTION, "INSPECTION_RECORD",
            STEP_DESTRUCTION, "DESTRUCTION_RECORD"
    );

    private static final Set<String> ITEM_CATEGORIES = Set.of("生产原料", "中间产品", "成品");

    // endregion

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private InspectionTaskStepMapper stepMapper;
    @Autowired
    private WorkOrderMapper workOrderMapper;
    @Autowired
    private ProductionPlanMapper productionPlanMapper;
    @Autowired
    private InspectionPlanService inspectionPlanService;
    @Autowired
    private InspectionRequestService inspectionRequestService;
    @Autowired
    private SamplingRecordService samplingRecordService;
    @Autowired
    private RetainedSampleService retainedSampleService;
    @Autowired
    private PreparationService preparationService;
    @Autowired
    private InspectionRecordService inspectionRecordService;
    @Autowired
    private DestructionRecordService destructionRecordService;
    @Autowired
    private BusinessFileService businessFileService;
    @Autowired
    private WorkOrderService workOrderService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    // endregion

    // region 查询
    // ===================================
    // 查询
    // ===================================

    @Override
    public PagedResult<InspectionTaskDtos.TaskSummary> queryTasks(String varietyCode, String batchNo,
                                                                  String itemCategory, String step,
                                                                  String status, String keyword,
                                                                  int pageIndex, int pageSize) {
        Page<InspectionTask> pageRequest = new Page<>(pageIndex + 1, pageSize);
        QueryWrapper<InspectionTask> wrapper = buildTaskWrapper(varietyCode, batchNo, itemCategory, step, status, keyword);
        // 默认不展示已归档任务；显式按状态查询时按状态精确匹配
        if (!StringUtils.hasText(status)) {
            wrapper.ne("task_status", STATUS_ARCHIVED);
        }
        Page<InspectionTask> result = page(pageRequest, wrapper);
        List<InspectionTaskDtos.TaskSummary> items = buildSummaries(result.getRecords());

        PagedResult<InspectionTaskDtos.TaskSummary> paged = new PagedResult<>();
        paged.setItems(items);
        paged.setTotalCount(result.getTotal());
        paged.setPageIndex(pageIndex);
        paged.setPageSize(pageSize);
        return paged;
    }

    @Override
    public PagedResult<InspectionTaskDtos.BatchSummary> queryBatches(String varietyCode, String batchNo,
                                                                     String itemCategory, String step,
                                                                     String status, String keyword,
                                                                     int pageIndex, int pageSize) {
        List<InspectionTaskDtos.BatchSummary> all = loadBatchSummaries(
                varietyCode, batchNo, itemCategory, step, status, keyword);
        int safePageSize = Math.max(pageSize, 1);
        int from = Math.min(Math.max(pageIndex, 0) * safePageSize, all.size());
        int to = Math.min(from + safePageSize, all.size());

        PagedResult<InspectionTaskDtos.BatchSummary> paged = new PagedResult<>();
        paged.setItems(all.subList(from, to));
        paged.setTotalCount(all.size());
        paged.setPageIndex(pageIndex);
        paged.setPageSize(pageSize);
        return paged;
    }

    /**
     * 加载批次汇总，列表、看板和批次详情共用
     */
    private List<InspectionTaskDtos.BatchSummary> loadBatchSummaries(String varietyCode, String batchNo,
                                                                     String itemCategory, String step,
                                                                     String status, String keyword) {
        QueryWrapper<InspectionTask> wrapper = buildTaskWrapper(varietyCode, batchNo, itemCategory, step, status, keyword);
        // 批次视图不展示已归档任务
        wrapper.ne("task_status", STATUS_ARCHIVED);
        // 批次视图按工单聚合；生产原料任务不关联工单，只在任务视图展示
        wrapper.isNotNull("work_order_id");
        List<InspectionTask> tasks = list(wrapper);
        Map<String, List<InspectionTask>> grouped = new LinkedHashMap<>();
        for (InspectionTask task : tasks) {
            grouped.computeIfAbsent(batchGroupKey(task), key -> new ArrayList<>()).add(task);
        }
        List<List<InspectionTask>> groups = new ArrayList<>(grouped.values());
        groups.sort((left, right) -> latestUpdated(right).compareTo(latestUpdated(left)));
        return groups.stream().map(this::buildBatchSummary).collect(Collectors.toList());
    }

    @Override
    public InspectionTaskDtos.BatchSummary queryBatch(Long workOrderId) {
        if (workOrderId == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        List<InspectionTask> tasks = list(new QueryWrapper<InspectionTask>()
                .eq("work_order_id", workOrderId)
                .ne("task_status", STATUS_ARCHIVED)
                .orderByAsc("id"));
        if (tasks.isEmpty()) {
            throw new IllegalArgumentException("检验批次不存在");
        }
        return buildBatchSummary(tasks);
    }

    /**
     * 查询检验看板统计
     * <p>
     * 统计口径：
     * <ul>
     *   <li>任务维度统计全部未删除、未作废、未归档的检验任务，包含无工单的生产原料任务；</li>
     *   <li>批次维度只统计挂工单的任务，按工单/批次聚合；</li>
     *   <li>待办 = 请检/检验计划，检验中 = 取样至销毁（尚未办结），已完成 = 全部办结（DONE）；</li>
     *   <li>环节批次数按“批次内至少一条任务处于该环节”统计，与按环节筛选列表一致。</li>
     * </ul>
     * </p>
     */
    @Override
    public InspectionTaskDtos.BoardStats queryBoardStats(String varietyCode, String batchNo,
                                                         String itemCategory, String status,
                                                         String keyword) {
        // 统计范围：全部任务（含无工单任务），已作废、已归档任务不计入
        QueryWrapper<InspectionTask> wrapper = buildTaskWrapper(
                varietyCode, batchNo, itemCategory, null, status, keyword);
        wrapper.ne("task_status", STATUS_CANCELLED);
        wrapper.ne("task_status", STATUS_ARCHIVED);
        List<InspectionTask> tasks = list(wrapper);

        InspectionTaskDtos.BoardStats stats = new InspectionTaskDtos.BoardStats();
        stats.setTaskTotal(tasks.size());

        // 六步环节计数：任务数按全部任务统计
        Map<String, InspectionTaskDtos.StepCount> stepMap = new LinkedHashMap<>();
        for (String stepCode : STEP_ORDER) {
            stepMap.put(stepCode, new InspectionTaskDtos.StepCount(
                    stepCode, STEP_NAMES.getOrDefault(stepCode, stepCode)));
        }

        int todoTasks = 0;
        int inspectingTasks = 0;
        int completedTasks = 0;
        for (InspectionTask task : tasks) {
            String step = task.getCurrentStep();
            if (STEP_DONE.equals(step)) {
                completedTasks++;
            } else if (step != null && INSPECTING_STEPS.contains(step)) {
                inspectingTasks++;
            } else {
                // 请检/检验计划及历史空值均视为待办
                todoTasks++;
            }
            InspectionTaskDtos.StepCount stepCount = stepMap.get(step);
            if (stepCount != null) {
                stepCount.setTaskCount(stepCount.getTaskCount() + 1);
            }
        }

        // 批次维度：只统计挂工单的任务，按工单/批次聚合
        Map<String, List<InspectionTask>> grouped = new LinkedHashMap<>();
        for (InspectionTask task : tasks) {
            if (task.getWorkOrderId() == null) {
                continue;
            }
            grouped.computeIfAbsent(batchGroupKey(task), key -> new ArrayList<>()).add(task);
        }

        int todoBatches = 0;
        int inspectingBatches = 0;
        int completedBatches = 0;
        int unqualifiedBatches = 0;
        for (List<InspectionTask> group : grouped.values()) {
            boolean allCompleted = group.stream()
                    .allMatch(task -> STEP_DONE.equals(task.getCurrentStep()));
            boolean anyInspecting = group.stream()
                    .anyMatch(task -> task.getCurrentStep() != null
                            && INSPECTING_STEPS.contains(task.getCurrentStep()));
            if (allCompleted) {
                completedBatches++;
            } else if (anyInspecting) {
                inspectingBatches++;
            } else {
                todoBatches++;
            }
            // 批次内每个任务所处环节都计入对应批次数，保证与按环节筛选列表一致
            Set<String> batchSteps = group.stream()
                    .map(InspectionTask::getCurrentStep)
                    .filter(stepMap::containsKey)
                    .collect(Collectors.toSet());
            for (String step : batchSteps) {
                stepMap.get(step).setBatchCount(stepMap.get(step).getBatchCount() + 1);
            }
            // 检验结论来自检验记录，复用批次汇总的结论判定
            if ("不合格".equals(buildBatchSummary(group).getBatchStatus())) {
                unqualifiedBatches++;
            }
        }

        stats.setBatchTotal(grouped.size());
        stats.setTodoBatches(todoBatches);
        stats.setInspectingBatches(inspectingBatches);
        stats.setCompletedBatches(completedBatches);
        stats.setUnqualifiedBatches(unqualifiedBatches);
        stats.setTodoTasks(todoTasks);
        stats.setInspectingTasks(inspectingTasks);
        stats.setCompletedTasks(completedTasks);
        stats.setStepCounts(new ArrayList<>(stepMap.values()));
        return stats;
    }

    /**
     * 构建任务查询条件，列表与批次汇总共用
     */
    private QueryWrapper<InspectionTask> buildTaskWrapper(String varietyCode, String batchNo,
                                                          String itemCategory, String step,
                                                          String status, String keyword) {
        QueryWrapper<InspectionTask> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(varietyCode)) {
            wrapper.eq("preparation_code", varietyCode);
        }
        if (StringUtils.hasText(batchNo)) {
            wrapper.like("batch_no", batchNo);
        }
        if (StringUtils.hasText(itemCategory)) {
            wrapper.eq("item_category", itemCategory);
        }
        if (StringUtils.hasText(step)) {
            wrapper.eq("current_step", step);
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq("task_status", status);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like("task_code", keyword)
                    .or().like("work_order_code", keyword)
                    .or().like("preparation_name", keyword)
                    .or().like("batch_no", keyword));
        }
        wrapper.orderByDesc("updated_time");
        return wrapper;
    }

    /**
     * 批次分组键：优先工单ID，其次工单编号，最后任务ID
     */
    private String batchGroupKey(InspectionTask task) {
        if (task.getWorkOrderId() != null) {
            return "WO:" + task.getWorkOrderId();
        }
        if (StringUtils.hasText(task.getWorkOrderCode())) {
            return "WOC:" + task.getWorkOrderCode();
        }
        return "TASK:" + task.getId();
    }

    /**
     * 取分组内最近更新时间，用于批次排序
     */
    private LocalDateTime latestUpdated(List<InspectionTask> group) {
        return group.stream()
                .map(InspectionTask::getUpdatedTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(LocalDateTime.MIN);
    }

    /**
     * 将同一工单/批次下的任务汇总为批次视图
     */
    private InspectionTaskDtos.BatchSummary buildBatchSummary(List<InspectionTask> group) {
        InspectionTask sample = group.stream()
                .filter(task -> StringUtils.hasText(task.getBatchNo()))
                .findFirst()
                .orElse(group.get(0));
        List<InspectionTaskDtos.TaskSummary> tasks = buildSummaries(group);

        InspectionTaskDtos.BatchSummary dto = new InspectionTaskDtos.BatchSummary();
        dto.setWorkOrderId(sample.getWorkOrderId());
        dto.setWorkOrderCode(sample.getWorkOrderCode());
        dto.setPlanNumber(sample.getPlanNumber());
        dto.setPreparationCode(sample.getPreparationCode());
        dto.setPreparationName(sample.getPreparationName());
        dto.setBatchNo(sample.getBatchNo());
        dto.setSpec(sample.getSpec());
        dto.setTaskCount(tasks.size());
        dto.setCompletedCount((int) tasks.stream()
                .filter(task -> STEP_DONE.equals(task.getCurrentStep()))
                .count());
        dto.setTasks(tasks);

        String currentStep = tasks.stream()
                .map(InspectionTaskDtos.TaskSummary::getCurrentStep)
                .filter(StringUtils::hasText)
                .min(Comparator.comparingInt(this::stepOrder))
                .orElse(STEP_REQUEST);
        dto.setCurrentStep(currentStep);

        boolean anyUnqualified = tasks.stream()
                .anyMatch(task -> "不合格".equals(task.getInspectionConclusion()));
        boolean allQualified = !tasks.isEmpty() && tasks.stream()
                .allMatch(task -> "合格".equals(task.getInspectionConclusion()));
        boolean anyQualified = tasks.stream()
                .anyMatch(task -> "合格".equals(task.getInspectionConclusion()));
        if (anyUnqualified) {
            dto.setInspectionConclusion("不合格");
        } else if (allQualified) {
            dto.setInspectionConclusion("合格");
        } else if (anyQualified) {
            dto.setInspectionConclusion("部分合格");
        }

        if (anyUnqualified) {
            dto.setBatchStatus("不合格");
        } else if (STEP_DONE.equals(currentStep)) {
            dto.setBatchStatus("已完成");
        } else if (STEP_DESTRUCTION.equals(currentStep)) {
            dto.setBatchStatus("待销毁");
        } else if (STEP_RETENTION.equals(currentStep)) {
            dto.setBatchStatus("留样中");
        } else if (STEP_INSPECTION.equals(currentStep)) {
            dto.setBatchStatus("检验中");
        } else {
            dto.setBatchStatus("进行中");
        }
        return dto;
    }

    /**
     * 环节顺序，用于取批次内最靠前的未完成环节
     */
    private int stepOrder(String step) {
        if (STEP_REQUEST.equals(step)) {
            return 0;
        }
        if (STEP_PLAN.equals(step)) {
            return 1;
        }
        if (STEP_SAMPLING.equals(step)) {
            return 2;
        }
        if (STEP_INSPECTION.equals(step)) {
            return 3;
        }
        if (STEP_RETENTION.equals(step)) {
            return 4;
        }
        if (STEP_DESTRUCTION.equals(step)) {
            return 5;
        }
        return 6;
    }

    private List<InspectionTaskDtos.TaskSummary> buildSummaries(List<InspectionTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, InspectionPlan> plans = loadMap(tasks.stream().map(InspectionTask::getPlanRefId),
                inspectionPlanService::listByIds, InspectionPlan::getId);
        Map<Long, InspectionRequest> requests = loadMap(tasks.stream().map(InspectionTask::getRequestRefId),
                inspectionRequestService::listByIds, InspectionRequest::getId);
        Map<Long, SamplingRecord> samplings = loadMap(tasks.stream().map(InspectionTask::getSamplingRefId),
                samplingRecordService::listByIds, SamplingRecord::getId);
        Map<Long, RetainedSample> retentions = loadMap(tasks.stream().map(InspectionTask::getRetentionRefId),
                retainedSampleService::listByIds, RetainedSample::getId);
        Map<Long, InspectionRecord> inspections = loadMap(tasks.stream().map(InspectionTask::getInspectionRefId),
                inspectionRecordService::listByIds, InspectionRecord::getId);
        Map<Long, DestructionRecord> destructions = loadMap(tasks.stream().map(InspectionTask::getDestructionRefId),
                destructionRecordService::listByIds, DestructionRecord::getId);

        return tasks.stream().map(t -> {
            InspectionTaskDtos.TaskSummary dto = new InspectionTaskDtos.TaskSummary();
            dto.setId(t.getId());
            dto.setTaskCode(t.getTaskCode());
            dto.setWorkOrderId(t.getWorkOrderId());
            dto.setWorkOrderCode(t.getWorkOrderCode());
            dto.setPlanNumber(t.getPlanNumber());
            dto.setPreparationCode(t.getPreparationCode());
            dto.setPreparationName(t.getPreparationName());
            dto.setBatchNo(t.getBatchNo());
            dto.setSpec(t.getSpec());
            dto.setItemCategory(t.getItemCategory());
            dto.setObjectName(t.getObjectName());
            dto.setCurrentStep(t.getCurrentStep());
            dto.setTaskStatus(t.getTaskStatus());
            dto.setArchiveTime(t.getArchiveTime());
            dto.setArchiveBy(t.getArchiveBy());
            if (t.getPlanRefId() != null && plans.get(t.getPlanRefId()) != null) {
                dto.setPlanCode(plans.get(t.getPlanRefId()).getPlanCode());
            }
            if (t.getRequestRefId() != null && requests.get(t.getRequestRefId()) != null) {
                dto.setRequestCode(requests.get(t.getRequestRefId()).getInspectionCode());
            }
            if (t.getSamplingRefId() != null && samplings.get(t.getSamplingRefId()) != null) {
                dto.setSamplingCode(samplings.get(t.getSamplingRefId()).getSamplingCode());
            }
            if (t.getRetentionRefId() != null && retentions.get(t.getRetentionRefId()) != null) {
                dto.setRetentionCode(retentions.get(t.getRetentionRefId()).getRetainedCode());
                dto.setRetentionExpiryDate(retentions.get(t.getRetentionRefId()).getExpiryDate());
            }
            if (t.getInspectionRefId() != null && inspections.get(t.getInspectionRefId()) != null) {
                dto.setInspectionCode(inspections.get(t.getInspectionRefId()).getInspectionCode());
                dto.setInspectionConclusion(inspections.get(t.getInspectionRefId()).getConclusion());
            }
            if (t.getDestructionRefId() != null && destructions.get(t.getDestructionRefId()) != null) {
                dto.setDestructionCode(destructions.get(t.getDestructionRefId()).getDestructionCode());
            }
            return dto;
        }).collect(Collectors.toList());
    }

    private <T> Map<Long, T> loadMap(java.util.stream.Stream<Long> ids,
                                     Function<List<Long>, List<T>> loader,
                                     Function<T, Long> idGetter) {
        List<Long> idList = new ArrayList<>();
        ids.forEach(id -> {
            if (id != null && !idList.contains(id)) {
                idList.add(id);
            }
        });
        if (idList.isEmpty()) {
            return Collections.emptyMap();
        }
        List<T> list = loader.apply(idList);
        return list == null ? Collections.emptyMap()
                : list.stream().collect(Collectors.toMap(idGetter, Function.identity(), (a, b) -> a));
    }

    @Override
    public InspectionTaskDtos.TaskDetail getTaskDetail(Long id) {
        InspectionTask task = getTaskForView(id);
        InspectionTaskDtos.TaskDetail detail = new InspectionTaskDtos.TaskDetail();
        detail.setId(task.getId());
        detail.setTaskCode(task.getTaskCode());
        detail.setWorkOrderId(task.getWorkOrderId());
        detail.setWorkOrderCode(task.getWorkOrderCode());
        detail.setPlanNumber(task.getPlanNumber());
        detail.setPreparationCode(task.getPreparationCode());
        detail.setPreparationName(task.getPreparationName());
        detail.setBatchNo(task.getBatchNo());
        detail.setItemCategory(task.getItemCategory());
        detail.setObjectName(task.getObjectName());
        detail.setSpec(task.getSpec());
        detail.setCurrentStep(task.getCurrentStep());
        detail.setTaskStatus(task.getTaskStatus());
        detail.setArchiveTime(task.getArchiveTime());
        detail.setArchiveBy(task.getArchiveBy());
        detail.setRetentionRequired(task.getRetentionRequired());
        detail.setDestructionRequired(task.getDestructionRequired());
        detail.setStartTime(task.getStartTime());
        detail.setCompleteTime(task.getCompleteTime());
        detail.setRemark(task.getRemark());

        Map<String, InspectionTaskStep> stepMap = listSteps(task.getId()).stream()
                .collect(Collectors.toMap(InspectionTaskStep::getStepCode, Function.identity(), (a, b) -> a));
        for (String stepCode : STEP_ORDER) {
            InspectionTaskStep step = stepMap.get(stepCode);
            InspectionTaskDtos.StepDetail dto = new InspectionTaskDtos.StepDetail();
            dto.setStepCode(stepCode);
            dto.setStepName(STEP_NAMES.get(stepCode));
            dto.setStepStatus(step == null ? STEP_STATUS_WAIT : step.getStepStatus());
            dto.setRefId(step == null ? null : step.getRefId());
            dto.setRefTable(step == null ? null : step.getRefTable());
            dto.setOperatorName(step == null ? null : step.getOperatorName());
            dto.setStartTime(step == null ? null : step.getStartTime());
            dto.setCompleteTime(step == null ? null : step.getCompleteTime());
            dto.setSkipReason(step == null ? null : step.getSkipReason());
            dto.setRemark(step == null ? null : step.getRemark());
            fillStepFields(dto, task, stepCode, step == null ? null : step.getRefId());
            detail.getSteps().add(dto);
        }
        return detail;
    }

    private void fillStepFields(InspectionTaskDtos.StepDetail dto, InspectionTask task,
                                String stepCode, Long refId) {
        if (refId == null) {
            return;
        }
        switch (stepCode) {
            case STEP_PLAN -> {
                InspectionPlan plan = inspectionPlanService.getById(refId);
                if (plan == null) return;
                dto.setCode(plan.getPlanCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("planCode", "计划编号", plan.getPlanCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("planPeriod", "计划周期", plan.getPlanPeriod()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("itemCategory", "被检品属性", task.getItemCategory()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionType", "检验类型", plan.getInspectionType()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("objectName", "检验对象", plan.getObjectName()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("batchNo", "批号", plan.getBatchNo()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("spec", "规格", plan.getSpec()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionSummary", "检验项目", plan.getInspectionSummary()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("planTime", "计划时间", str(plan.getPlanTime())));
                loadFiles(dto, STEP_PLAN, refId);
            }
            case STEP_REQUEST -> {
                InspectionRequest request = inspectionRequestService.getById(refId);
                if (request == null) return;
                dto.setCode(request.getInspectionCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionCode", "请检单号", request.getInspectionCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("requester", "请检人", request.getRequester()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("requestDepartment", "请检部门", request.getRequestDepartment()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("requestTime", "请检时间", str(request.getRequestTime())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("processName", "工序", request.getProcessName()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionItems", "检验项目", request.getInspectionItems()));
                loadFiles(dto, STEP_REQUEST, refId);
            }
            case STEP_SAMPLING -> {
                SamplingRecord sampling = samplingRecordService.getById(refId);
                if (sampling == null) return;
                dto.setCode(sampling.getSamplingCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("samplingCode", "取样编号", sampling.getSamplingCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("sampler", "取样人", sampling.getSampler()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("samplingTime", "取样时间", str(sampling.getSamplingTime())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("samplingQuantity", "取样量", sampling.getSamplingQuantity()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("samplingLocation", "取样地点", sampling.getSamplingLocation()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("samplingMethod", "取样方法", sampling.getSamplingMethod()));
                loadFiles(dto, STEP_SAMPLING, refId);
            }
            case STEP_RETENTION -> {
                RetainedSample retained = retainedSampleService.getById(refId);
                if (retained == null) return;
                dto.setCode(retained.getRetainedCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("retainedCode", "留样编号", retained.getRetainedCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("retainedQuantity", "留样量", retained.getRetainedQuantity()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("retainedDate", "留样日期", str(retained.getRetainedDate())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("expiryDate", "留样期限", str(retained.getExpiryDate())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("storageLocation", "存放位置", retained.getStorageLocation()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("status", "状态", retained.getStatus()));
                loadFiles(dto, STEP_RETENTION, refId);
            }
            case STEP_INSPECTION -> {
                InspectionRecord record = inspectionRecordService.getById(refId);
                if (record == null) return;
                dto.setCode(record.getInspectionCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionCode", "检验编号", record.getInspectionCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspector", "检验人", record.getInspector()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("reviewer", "复核人", record.getReviewer()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("startTime", "开始时间", str(record.getStartTime())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("endTime", "结束时间", str(record.getEndTime())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("inspectionItem", "检验项目", record.getInspectionItem()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("conclusion", "结论", record.getConclusion()));
                loadFiles(dto, STEP_INSPECTION, refId);
            }
            case STEP_DESTRUCTION -> {
                DestructionRecord record = destructionRecordService.getById(refId);
                if (record == null) return;
                dto.setCode(record.getDestructionCode());
                dto.getFields().add(new InspectionTaskDtos.FieldItem("destructionCode", "销毁编号", record.getDestructionCode()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("recordType", "销毁类型", record.getRecordType()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("destroyDate", "销毁日期", str(record.getDestroyDate())));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("destroyerName", "销毁人", record.getDestroyerName()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("destroyReason", "销毁原因", record.getDestroyReason()));
                dto.getFields().add(new InspectionTaskDtos.FieldItem("status", "状态", record.getStatus()));
                loadFiles(dto, STEP_DESTRUCTION, refId);
            }
            default -> {
            }
        }
    }

    private void loadFiles(InspectionTaskDtos.StepDetail dto, String stepCode, Long refId) {
        String bizType = STEP_BIZ_TYPES.get(stepCode);
        if (bizType == null) return;
        List<BusinessFileDto> files = businessFileService.list(bizType, refId, null, null);
        if (files == null) return;
        for (BusinessFileDto file : files) {
            InspectionTaskDtos.FileItem item = new InspectionTaskDtos.FileItem();
            item.setFileId(file.getFileId());
            item.setName(file.getOriginalName());
            item.setSize(file.getFileSize());
            item.setTime(str(file.getCreatedTime()));
            item.setUploader("");
            dto.getFiles().add(item);
        }
    }

    // endregion

    // region 创建与步骤办理
    // ===================================
    // 创建与步骤办理
    // ===================================

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail createTask(InspectionTaskDtos.CreateTaskRequest request) {
        if (request == null || request.getWorkOrderId() == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        String itemCategory = StringUtils.hasText(request.getItemCategory()) ? request.getItemCategory() : "成品";
        if (!ITEM_CATEGORIES.contains(itemCategory)) {
            throw new IllegalArgumentException("被检品属性不合法");
        }
        WorkOrder workOrder = workOrderMapper.selectById(request.getWorkOrderId());
        if (workOrder == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        String batchNo = workOrder.getBatchNumber() == null ? "" : workOrder.getBatchNumber();
        // 同一工单+品类+批号下允许存在多条任务（每张请检单一条），只复用尚未关联请检单的任务
        InspectionTask exist = getOne(new QueryWrapper<InspectionTask>()
                .eq("work_order_id", workOrder.getWorkOrderId())
                .eq("item_category", itemCategory)
                .eq("batch_no", batchNo)
                .isNull("request_ref_id")
                .ne("task_status", STATUS_CANCELLED)
                .ne("task_status", STATUS_ARCHIVED)
                .orderByAsc("id")
                .last("LIMIT 1"), false);
        if (exist != null) {
            return getTaskDetail(exist.getId());
        }
        InspectionTask task = new InspectionTask();
        task.setTaskCode(generateTaskCode());
        task.setWorkOrderId(workOrder.getWorkOrderId());
        task.setWorkOrderCode(workOrder.getWorkOrderCode());
        task.setPlanId(workOrder.getPlanId() == null ? null : workOrder.getPlanId().longValue());
        ProductionPlan plan = workOrder.getPlanId() == null ? null : productionPlanMapper.selectById(workOrder.getPlanId());
        if (plan != null) {
            task.setPlanNumber(plan.getPlanNumber());
        }
        task.setPreparationId(workOrder.getPreparationId());
        task.setPreparationCode(workOrder.getPreparationCode());
        task.setPreparationName(workOrder.getPreparationName());
        task.setBatchNo(batchNo);
        task.setItemCategory(itemCategory);
        task.setObjectName(StringUtils.hasText(request.getObjectName()) ? request.getObjectName() : workOrder.getPreparationName());
        task.setSpec(workOrder.getPreparationId() == null ? null
                : java.util.Optional.ofNullable(preparationService.getById(workOrder.getPreparationId()))
                .map(p -> p.getSpec()).orElse(null));
        task.setCurrentStep(STEP_REQUEST);
        task.setTaskStatus(STATUS_WAIT);
        task.setRetentionRequired(request.getRetentionRequired() == null ? 1 : request.getRetentionRequired());
        task.setDestructionRequired(request.getDestructionRequired() == null ? 0 : request.getDestructionRequired());
        task.setRemark(request.getRemark());
        task.setIsDeleted(0);
        task.setVersion(1);
        save(task);

        createTaskSteps(task.getId());
        markStepRunning(task.getId(), STEP_REQUEST);
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completePlan(Long id, InspectionTaskDtos.PlanStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_PLAN);
        if (task.getRequestRefId() == null) {
            throw new IllegalArgumentException("请先完成请检");
        }
        InspectionPlan plan = task.getPlanRefId() == null ? new InspectionPlan() : inspectionPlanService.getById(task.getPlanRefId());
        if (plan == null) plan = new InspectionPlan();
        if (!StringUtils.hasText(plan.getPlanCode())) {
            plan.setPlanCode(StringUtils.hasText(request.getPlanCode()) ? request.getPlanCode() : inspectionPlanService.generateCode());
        }
        plan.setPlanPeriod(StringUtils.hasText(request.getPlanPeriod()) ? request.getPlanPeriod() : "");
        // 检验类型以任务被检品属性为准，避免前端传错或默认值造成计划类型与请检口径不一致
        String inspectionType = InspectionItemCategoryPolicy.inspectionTypeOf(task.getItemCategory());
        if (StringUtils.hasText(request.getInspectionType())
                && !inspectionType.equals(request.getInspectionType())) {
            log.warn("检验任务 {} 的检验类型 {} 与被检品属性 {} 不一致，已按被检品属性修正为 {}",
                    task.getTaskCode(), request.getInspectionType(), task.getItemCategory(), inspectionType);
        }
        plan.setInspectionType(inspectionType);
        plan.setObjectName(StringUtils.hasText(request.getObjectName()) ? request.getObjectName() : task.getObjectName());
        plan.setBatchNo(StringUtils.hasText(request.getBatchNo()) ? request.getBatchNo() : task.getBatchNo());
        plan.setSpec(StringUtils.hasText(request.getSpec()) ? request.getSpec() : task.getSpec());
        plan.setInspectionSummary(request.getInspectionSummary());
        plan.setPlanTime(request.getPlanTime() == null ? LocalDate.now() : request.getPlanTime());
        plan.setStatus(STATUS_DONE);
        plan.setRemark(request.getRemark());
        plan.setIsDeleted(0);
        if (plan.getId() == null) {
            inspectionPlanService.save(plan);
        } else {
            inspectionPlanService.updateById(plan);
        }
        task.setPlanRefId(plan.getId());
        completeStepAndAdvance(task, STEP_PLAN, "inspection_plan", plan.getId(),
                "检验计划 " + plan.getPlanCode() + " 已完成", request.getNextStep());
        syncFiles(STEP_PLAN, plan.getId(), request.getFileIds());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completeRequest(Long id, InspectionTaskDtos.RequestStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_REQUEST);
        InspectionRequest entity = new InspectionRequest();
        entity.setInspectionCode(StringUtils.hasText(request.getInspectionCode()) ? request.getInspectionCode() : inspectionRequestService.generateCode());
        entity.setWorkOrderId(task.getWorkOrderId());
        entity.setWorkOrderCode(task.getWorkOrderCode());
        entity.setInspectionPlanCode(null);
        entity.setPreparationCode(task.getPreparationCode());
        entity.setPreparationName(task.getPreparationName());
        entity.setItemCategory(StringUtils.hasText(request.getItemCategory()) ? request.getItemCategory() : task.getItemCategory());
        entity.setInspectionItemName(StringUtils.hasText(request.getInspectionItemName()) ? request.getInspectionItemName() : task.getObjectName());
        entity.setBatchNumber(StringUtils.hasText(request.getBatchNumber()) ? request.getBatchNumber() : task.getBatchNo());
        entity.setSpec(StringUtils.hasText(request.getSpec()) ? request.getSpec() : task.getSpec());
        entity.setProcessName(StringUtils.hasText(request.getProcessName()) ? request.getProcessName() : "");
        entity.setConfigQuantity(StringUtils.hasText(request.getConfigQuantity()) ? request.getConfigQuantity() : "");
        entity.setRequestDepartment(StringUtils.hasText(request.getRequestDepartment()) ? request.getRequestDepartment() : "");
        entity.setRequester(StringUtils.hasText(request.getRequester()) ? request.getRequester() : "系统");
        entity.setRequestTime(request.getRequestTime() == null ? LocalDateTime.now() : request.getRequestTime());
        entity.setInspectionItems(StringUtils.hasText(request.getInspectionItems()) ? request.getInspectionItems() : "");
        entity.setRemark(request.getRemark());
        entity.setIsDeleted(0);
        inspectionRequestService.save(entity);
        // 成品请检后回填工单检验开始时间（与请检页面口径一致）
        if (entity.getWorkOrderId() != null && entity.getRequestTime() != null
                && "成品".equals(entity.getItemCategory())) {
            workOrderService.syncWorkOrderTime(entity.getWorkOrderId(), "inspectionStart", entity.getRequestTime());
        }
        task.setRequestRefId(entity.getId());
        completeStepAndAdvance(task, STEP_REQUEST, "inspection_request", entity.getId(),
                "请检单 " + entity.getInspectionCode() + " 已创建", request.getNextStep());
        syncFiles(STEP_REQUEST, entity.getId(), request.getFileIds());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completeSampling(Long id, InspectionTaskDtos.SamplingStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_SAMPLING);
        // 检验计划可被显式跳过：此时无计划记录，取样单的计划编号留空即可
        InspectionPlan plan = task.getPlanRefId() == null ? null : inspectionPlanService.getById(task.getPlanRefId());
        SamplingRecord entity = new SamplingRecord();
        entity.setSamplingCode(StringUtils.hasText(request.getSamplingCode()) ? request.getSamplingCode() : samplingRecordService.generateCode());
        entity.setRelatedPlanCode(plan == null ? null : plan.getPlanCode());
        // 记录取样所属工单，批次详情按工单取取样记录，避免同批号跨品种串单
        entity.setWorkOrderId(task.getWorkOrderId());
        entity.setObjectName(task.getObjectName());
        entity.setItemCategory(task.getItemCategory());
        entity.setBatchNo(task.getBatchNo());
        entity.setSpec(task.getSpec());
        entity.setSamplingLocation(StringUtils.hasText(request.getLocation()) ? request.getLocation() : "");
        entity.setSamplingQuantity(StringUtils.hasText(request.getQuantity()) ? request.getQuantity() : "");
        entity.setSamplingCount(request.getCount());
        entity.setSamplingMethod(request.getMethod());
        entity.setSampler(StringUtils.hasText(request.getSampler()) ? request.getSampler() : "系统");
        entity.setSamplingTime(request.getSamplingTime() == null ? LocalDateTime.now() : request.getSamplingTime());
        entity.setRemark(request.getRemark());
        entity.setIsDeleted(0);
        samplingRecordService.save(entity);
        task.setSamplingRefId(entity.getId());
        completeStepAndAdvance(task, STEP_SAMPLING, "sampling_record", entity.getId(),
                "取样记录 " + entity.getSamplingCode() + " 已创建", request.getNextStep());
        syncFiles(STEP_SAMPLING, entity.getId(), request.getFileIds());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completeRetention(Long id, InspectionTaskDtos.RetentionStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_RETENTION);
        if (task.getInspectionRefId() == null) {
            throw new IllegalArgumentException("请先完成检验记录");
        }
        InspectionRequest requestEntity = task.getRequestRefId() == null ? null
                : inspectionRequestService.getById(task.getRequestRefId());
        RetainedSample entity = task.getRetentionRefId() == null ? new RetainedSample()
                : retainedSampleService.getById(task.getRetentionRefId());
        if (entity == null) {
            entity = new RetainedSample();
        }
        if (!StringUtils.hasText(entity.getRetainedCode())) {
            entity.setRetainedCode(StringUtils.hasText(request.getRetainedCode())
                    ? request.getRetainedCode() : retainedSampleService.generateCode());
        }
        entity.setRelatedInspectionCode(requestEntity == null ? null : requestEntity.getInspectionCode());
        entity.setMaterialName(task.getObjectName());
        entity.setItemCategory(task.getItemCategory());
        entity.setBatchNo(task.getBatchNo());
        entity.setSpec(task.getSpec());
        entity.setRetainedQuantity(StringUtils.hasText(request.getQuantity()) ? request.getQuantity() : "");
        LocalDate retainedDate = request.getRetainedDate() == null ? LocalDate.now() : request.getRetainedDate();
        entity.setRetainedDate(retainedDate);
        entity.setExpiryDate(request.getExpiryDate() == null ? retainedDate.plusYears(2) : request.getExpiryDate());
        entity.setStorageLocation(StringUtils.hasText(request.getStorageLocation()) ? request.getStorageLocation() : "");
        entity.setObservationRecord(request.getObservationRecord());
        entity.setStatus("留样中");
        entity.setRemark(request.getRemark());
        entity.setIsDeleted(0);
        if (entity.getId() == null) {
            retainedSampleService.save(entity);
        } else {
            retainedSampleService.updateById(entity);
        }
        task.setRetentionRefId(entity.getId());
        completeStepAndAdvance(task, STEP_RETENTION, "retained_sample", entity.getId(),
                "留样记录 " + entity.getRetainedCode() + " 已创建", request.getNextStep());
        syncFiles(STEP_RETENTION, entity.getId(), request.getFileIds());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completeInspection(Long id, InspectionTaskDtos.InspectionStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_INSPECTION);
        if (task.getSamplingRefId() == null) {
            throw new IllegalArgumentException("请先完成取样");
        }
        SamplingRecord sampling = samplingRecordService.getById(task.getSamplingRefId());
        InspectionRequest requestEntity = task.getRequestRefId() == null ? null
                : inspectionRequestService.getById(task.getRequestRefId());
        InspectionRecord entity = task.getInspectionRefId() == null ? new InspectionRecord()
                : inspectionRecordService.getById(task.getInspectionRefId());
        if (entity == null) entity = new InspectionRecord();
        if (!StringUtils.hasText(entity.getInspectionCode())) {
            entity.setInspectionCode(StringUtils.hasText(request.getInspectionCode()) ? request.getInspectionCode() : inspectionRecordService.generateCode());
        }
        entity.setRelatedSamplingCode(sampling == null ? null : sampling.getSamplingCode());
        entity.setRelatedInspectionRequestCode(requestEntity == null ? null : requestEntity.getInspectionCode());
        entity.setWorkOrderId(task.getWorkOrderId());
        entity.setWorkOrderCode(task.getWorkOrderCode());
        entity.setObjectName(task.getObjectName());
        entity.setItemCategory(task.getItemCategory());
        entity.setPreparationName(task.getPreparationName());
        entity.setPreparationCode(task.getPreparationCode());
        entity.setBatchNo(task.getBatchNo());
        entity.setSpec(task.getSpec());
        entity.setInspectionBasis(StringUtils.hasText(request.getInspectionBasis()) ? request.getInspectionBasis() : "");
        entity.setInspectionItem(StringUtils.hasText(request.getInspectionItem()) ? request.getInspectionItem() : "");
        entity.setInspector(StringUtils.hasText(request.getInspector()) ? request.getInspector() : "");
        entity.setReviewer(StringUtils.hasText(request.getReviewer()) ? request.getReviewer() : "");
        entity.setStartTime(request.getStartTime() == null ? LocalDateTime.now() : request.getStartTime());
        entity.setEndTime(request.getEndTime() == null ? LocalDateTime.now() : request.getEndTime());
        entity.setConclusion(StringUtils.hasText(request.getConclusion()) ? request.getConclusion() : "待检");
        entity.setRemark(request.getRemark());
        entity.setIsDeleted(0);
        if (entity.getId() == null) {
            inspectionRecordService.save(entity);
        } else {
            inspectionRecordService.updateById(entity);
        }
        task.setInspectionRefId(entity.getId());
        // 成品检验合格后回填工单检验结束时间并联动工单/计划状态
        inspectionRecordService.syncWorkOrderInspectionEnd(entity);
        completeStepAndAdvance(task, STEP_INSPECTION, "inspection_record", entity.getId(),
                "检验记录 " + entity.getInspectionCode() + " 已保存", request.getNextStep());
        syncFiles(STEP_INSPECTION, entity.getId(), request.getFileIds());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail completeDestruction(Long id, InspectionTaskDtos.DestructionStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        ensureStep(task, STEP_DESTRUCTION);
        if (task.getRetentionRefId() == null) {
            // 留样被显式跳过时允许直接销毁；要求留样的任务仍需先完成留样
            InspectionTaskStep retentionStep = getStep(task.getId(), STEP_RETENTION);
            boolean retentionSkipped = retentionStep != null
                    && STEP_STATUS_SKIP.equals(retentionStep.getStepStatus());
            if (!retentionSkipped) {
                throw new IllegalArgumentException("请先完成留样");
            }
        }
        DestructionRecordSaveDto dto = new DestructionRecordSaveDto();
        dto.setRecordType(StringUtils.hasText(request.getRecordType()) ? request.getRecordType() : "留样及稳定性考察产品销毁");
        dto.setDestroyReason(request.getDestroyReason());
        dto.setDestroyMethod(request.getDestroyMethod());
        dto.setDestroyLocation(request.getDestroyLocation());
        dto.setApplicantName(request.getApplicantName());
        dto.setApplyDate(request.getApplyDate());
        dto.setApproverName(request.getApproverName());
        dto.setApproveDate(request.getApproveDate());
        dto.setDestroyerName(request.getDestroyerName());
        dto.setDestroyDate(request.getDestroyDate() == null ? LocalDate.now() : request.getDestroyDate());
        dto.setSupervisorName(request.getSupervisorName());
        dto.setSuperviseDate(request.getSuperviseDate());
        dto.setRemark(request.getRemark());
        DestructionRecordDetailSaveDto detail = new DestructionRecordDetailSaveDto();
        detail.setMaterialName(task.getObjectName());
        detail.setSpec(task.getSpec());
        detail.setBatchNo(task.getBatchNo());
        detail.setQuantity(BigDecimal.ONE);
        detail.setRetainedSampleId(task.getRetentionRefId());
        dto.setDetails(List.of(detail));
        dto.setAttachmentFileIds(request.getFileIds());
        DestructionRecord entity = destructionRecordService.create(dto);
        task.setDestructionRefId(entity.getId());
        completeStepAndAdvance(task, STEP_DESTRUCTION, "destruction_record", entity.getId(),
                "销毁记录 " + entity.getDestructionCode() + " 已创建", request.getNextStep());
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail skipStep(Long id, InspectionTaskDtos.SkipStepRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        if (STEP_PLAN.equals(request.getStepCode())) {
            // 检验计划不是所有被检品都必须：允许跳过，直接进入取样，不生成 inspection_plan 记录
            ensureStep(task, STEP_PLAN);
            skipStepAndMove(task, STEP_PLAN, request.getReason(), request.getNextStep());
        } else if (STEP_RETENTION.equals(request.getStepCode())) {
            ensureStep(task, STEP_RETENTION);
            skipStepAndMove(task, STEP_RETENTION, request.getReason(), request.getNextStep());
        } else if (STEP_DESTRUCTION.equals(request.getStepCode())) {
            ensureStep(task, STEP_DESTRUCTION);
            skipStepAndMove(task, STEP_DESTRUCTION, request.getReason(), request.getNextStep());
        } else {
            throw new IllegalArgumentException("只允许跳过检验计划、留样或销毁");
        }
        return getTaskDetail(task.getId());
    }

    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail cancelTask(Long id, InspectionTaskDtos.CancelRequest request) {
        InspectionTask task = getTaskOrThrow(id);
        if (STATUS_DONE.equals(task.getTaskStatus())) {
            throw new IllegalArgumentException("已完成的任务不能作废");
        }
        task.setTaskStatus(STATUS_CANCELLED);
        task.setRemark(request == null ? task.getRemark() : request.getReason());
        updateById(task);
        return getTaskDetail(task.getId());
    }

    /**
     * 归档检验任务
     * <p>
     * 仅“待开始/进行中”的任务可归档；归档后任务只读，默认不在任务列表、批次视图和看板中展示，
     * 且不可解除归档。使用条件更新避免与办理操作并发互相覆盖。
     * </p>
     *
     * @param id 任务ID
     * @return 任务详情
     */
    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail archiveTask(Long id) {
        InspectionTask task = getTaskForView(id);
        String status = task.getTaskStatus();
        if (STATUS_ARCHIVED.equals(status)) {
            throw new IllegalArgumentException("检验任务已归档，不能重复归档");
        }
        if (STATUS_CANCELLED.equals(status)) {
            throw new IllegalArgumentException("已作废的检验任务不能归档");
        }
        if (STATUS_DONE.equals(status)) {
            throw new IllegalArgumentException("已完成的任务不能归档");
        }
        if (!STATUS_WAIT.equals(status) && !STATUS_RUN.equals(status)) {
            throw new IllegalArgumentException("当前任务状态不支持归档");
        }
        // 条件更新：只有仍处于待开始/进行中时才归档，避免与办理操作并发覆盖
        InspectionTask patch = new InspectionTask();
        patch.setTaskStatus(STATUS_ARCHIVED);
        patch.setArchiveTime(LocalDateTime.now());
        patch.setArchiveBy(EntityUtils.getCurrentUserId());
        boolean updated = update(patch, new QueryWrapper<InspectionTask>()
                .eq("id", id)
                .in("task_status", List.of(STATUS_WAIT, STATUS_RUN)));
        if (!updated) {
            // 并发下状态已变化，重新读取后给出准确提示
            InspectionTask latest = getTaskForView(id);
            if (STATUS_ARCHIVED.equals(latest.getTaskStatus())) {
                throw new IllegalArgumentException("检验任务已归档，不能重复归档");
            }
            if (STATUS_DONE.equals(latest.getTaskStatus())) {
                throw new IllegalArgumentException("已完成的任务不能归档");
            }
            if (STATUS_CANCELLED.equals(latest.getTaskStatus())) {
                throw new IllegalArgumentException("已作废的检验任务不能归档");
            }
            throw new IllegalArgumentException("任务状态已变化，请刷新后重试");
        }
        return getTaskDetail(id);
    }

    // endregion

    // region 由请检单生成任务
    // ===================================
    // 由请检单生成任务
    // ===================================

    /**
     * 根据已保存的请检单自动生成检验任务（一张请检单对应一张任务）
     * <p>
     * 请检单已由请检页面创建，任务生成后直接完成“请检”环节并推进到“检验计划”。
     * 若工单下已存在未关联请检单的任务（检验任务页先行创建），则直接关联复用；
     * 生产原料请检单不关联工单，直接用请检单自身信息生成任务；
     * 请检单填写的检验计划编号若在库中存在，则自动关联并跳过计划环节。
     * </p>
     *
     * @param request 已保存的请检单
     * @return 任务详情；既无工单又被检品属性不合法时返回 null
     */
    @Override
    @Transactional
    public InspectionTaskDtos.TaskDetail createTaskFromRequest(InspectionRequest request) {
        if (request == null || request.getId() == null) {
            throw new IllegalArgumentException("请检单不能为空");
        }
        // 幂等：同一张请检单只生成一张任务
        InspectionTask linked = getOne(new QueryWrapper<InspectionTask>()
                .eq("request_ref_id", request.getId()), false);
        if (linked != null) {
            return getTaskDetail(linked.getId());
        }
        WorkOrder workOrder = resolveWorkOrder(request);
        if (workOrder == null && !ITEM_CATEGORIES.contains(request.getItemCategory())) {
            // 既无工单又无合法被检品属性，无法建任务
            log.warn("请检单 {} 未关联工单且被检品属性不合法，跳过自动生成检验任务", request.getInspectionCode());
            return null;
        }
        String itemCategory = ITEM_CATEGORIES.contains(request.getItemCategory())
                ? request.getItemCategory() : "成品";
        String batchNo = StringUtils.hasText(request.getBatchNumber())
                ? request.getBatchNumber()
                : (workOrder == null || workOrder.getBatchNumber() == null ? "" : workOrder.getBatchNumber());

        // 复用检验任务页先行创建、尚未关联请检单的任务（任务页创建的任务一定带工单）
        InspectionTask task = null;
        if (workOrder != null) {
            task = getOne(new QueryWrapper<InspectionTask>()
                    .eq("work_order_id", workOrder.getWorkOrderId())
                    .eq("item_category", itemCategory)
                    .eq("batch_no", batchNo)
                    .isNull("request_ref_id")
                    .eq("current_step", STEP_REQUEST)
                    .ne("task_status", STATUS_CANCELLED)
                    .ne("task_status", STATUS_ARCHIVED)
                    .orderByAsc("id")
                    .last("LIMIT 1"), false);
        }
        if (task == null) {
            task = buildTaskFromRequest(request, workOrder, itemCategory, batchNo);
            save(task);
            createTaskSteps(task.getId());
        } else {
            task.setRequestRefId(request.getId());
            if (task.getStartTime() == null) {
                task.setStartTime(request.getRequestTime());
            }
            // 中间品门禁请检：补写工序引用，供工序执行门禁按工单+工序定位任务
            if (task.getProcessTypeId() == null && request.getProcessTypeId() != null) {
                task.setProcessTypeId(request.getProcessTypeId());
            }
            if (task.getStepOrder() == null && request.getStepOrder() != null) {
                task.setStepOrder(request.getStepOrder());
            }
            updateById(task);
        }

        // 请检环节直接完成，任务推进到检验计划
        completeStepAndAdvance(task, STEP_REQUEST, "inspection_request", request.getId(),
                "请检单 " + request.getInspectionCode() + " 已创建", STEP_PLAN);
        linkPlanIfExists(task, request);
        return getTaskDetail(task.getId());
    }

    /**
     * 用请检单与工单信息组装检验任务（未保存）
     * <p>
     * 生产原料请检单不关联工单，工单为空时直接用请检单自身信息组装。
     * </p>
     */
    private InspectionTask buildTaskFromRequest(InspectionRequest request, WorkOrder workOrder,
                                                String itemCategory, String batchNo) {
        InspectionTask task = new InspectionTask();
        task.setTaskCode(generateTaskCode());
        if (workOrder != null) {
            task.setWorkOrderId(workOrder.getWorkOrderId());
            task.setWorkOrderCode(workOrder.getWorkOrderCode());
            task.setPlanId(workOrder.getPlanId());
            ProductionPlan plan = workOrder.getPlanId() == null ? null
                    : productionPlanMapper.selectById(workOrder.getPlanId());
            if (plan != null) {
                task.setPlanNumber(plan.getPlanNumber());
            }
            task.setPreparationId(workOrder.getPreparationId());
            task.setPreparationCode(StringUtils.hasText(workOrder.getPreparationCode())
                    ? workOrder.getPreparationCode() : request.getPreparationCode());
            task.setPreparationName(StringUtils.hasText(workOrder.getPreparationName())
                    ? workOrder.getPreparationName() : request.getPreparationName());
        } else {
            // 生产原料请检单没有工单，任务字段直接取请检单
            task.setWorkOrderId(null);
            task.setWorkOrderCode(StringUtils.hasText(request.getWorkOrderCode())
                    ? request.getWorkOrderCode() : null);
            task.setPreparationCode(request.getPreparationCode());
            task.setPreparationName(request.getPreparationName());
        }
        task.setBatchNo(batchNo);
        task.setItemCategory(itemCategory);
        task.setProcessTypeId(request.getProcessTypeId());
        task.setStepOrder(request.getStepOrder());
        task.setObjectName(StringUtils.hasText(request.getInspectionItemName())
                ? request.getInspectionItemName() : (workOrder == null ? null : workOrder.getPreparationName()));
        String spec = request.getSpec();
        if (!StringUtils.hasText(spec) && workOrder != null && workOrder.getPreparationId() != null) {
            spec = java.util.Optional.ofNullable(preparationService.getById(workOrder.getPreparationId()))
                    .map(p -> p.getSpec()).orElse(null);
        }
        task.setSpec(spec);
        task.setCurrentStep(STEP_REQUEST);
        task.setTaskStatus(STATUS_WAIT);
        // 成品需要留样与销毁，中间产品/生产原料不涉及
        task.setRetentionRequired("成品".equals(itemCategory) ? 1 : 0);
        task.setDestructionRequired("成品".equals(itemCategory) ? 1 : 0);
        task.setRequestRefId(request.getId());
        task.setStartTime(request.getRequestTime());
        task.setRemark("由请检单 " + request.getInspectionCode() + " 自动生成");
        task.setIsDeleted(0);
        task.setVersion(1);
        return task;
    }

    /**
     * 解析请检单关联的工单：优先按ID，其次按工单编号
     */
    private WorkOrder resolveWorkOrder(InspectionRequest request) {
        if (request.getWorkOrderId() != null) {
            WorkOrder workOrder = workOrderMapper.selectById(request.getWorkOrderId());
            if (workOrder != null) {
                return workOrder;
            }
        }
        if (StringUtils.hasText(request.getWorkOrderCode())) {
            return workOrderMapper.selectOne(new QueryWrapper<WorkOrder>()
                    .eq("work_order_code", request.getWorkOrderCode())
                    .last("LIMIT 1"));
        }
        return null;
    }

    /**
     * 请检单已填写且库中存在的检验计划：直接关联并完成计划环节
     */
    private void linkPlanIfExists(InspectionTask task, InspectionRequest request) {
        if (!StringUtils.hasText(request.getInspectionPlanCode()) || task.getPlanRefId() != null) {
            return;
        }
        InspectionPlan plan = inspectionPlanService.getOne(new QueryWrapper<InspectionPlan>()
                .eq("plan_code", request.getInspectionPlanCode())
                .last("LIMIT 1"), false);
        if (plan == null) {
            return;
        }
        // 关联存量计划时同步修正检验类型，保证与任务被检品属性一致
        String inspectionType = InspectionItemCategoryPolicy.inspectionTypeOf(task.getItemCategory());
        if (!inspectionType.equals(plan.getInspectionType())) {
            log.warn("检验计划 {} 的检验类型 {} 与任务 {} 的被检品属性 {} 不一致，已修正为 {}",
                    plan.getPlanCode(), plan.getInspectionType(), task.getTaskCode(),
                    task.getItemCategory(), inspectionType);
            plan.setInspectionType(inspectionType);
            inspectionPlanService.updateById(plan);
        }
        task.setPlanRefId(plan.getId());
        completeStepAndAdvance(task, STEP_PLAN, "inspection_plan", plan.getId(),
                "关联检验计划 " + plan.getPlanCode() + " 已完成", STEP_SAMPLING);
    }

    // endregion

    // region 内部流程工具
    // ===================================
    // 内部流程工具
    // ===================================

    /**
     * 查询任务用于查看：允许已作废、已归档等所有状态
     */
    private InspectionTask getTaskForView(Long id) {
        InspectionTask task = getById(id);
        if (task == null) {
            throw new IllegalArgumentException("检验任务不存在");
        }
        return task;
    }

    /**
     * 查询任务用于办理：已作废、已归档任务不可再办理
     */
    private InspectionTask getTaskOrThrow(Long id) {
        InspectionTask task = getTaskForView(id);
        if (STATUS_CANCELLED.equals(task.getTaskStatus())) {
            throw new IllegalArgumentException("检验任务已作废");
        }
        if (STATUS_ARCHIVED.equals(task.getTaskStatus())) {
            throw new IllegalArgumentException("检验任务已归档，不能办理");
        }
        return task;
    }

    private void ensureStep(InspectionTask task, String stepCode) {
        if (!stepCode.equals(task.getCurrentStep())) {
            throw new IllegalArgumentException("当前环节为 " + STEP_NAMES.getOrDefault(task.getCurrentStep(), task.getCurrentStep())
                    + "，不能办理 " + STEP_NAMES.get(stepCode));
        }
    }

    /**
     * 完成指定环节并按前端目标或固定顺序流转
     *
     * @param task     当前任务
     * @param stepCode 本次办理的环节
     * @param refTable 业务表名
     * @param refId    业务记录ID
     * @param remark   步骤备注
     * @param nextStep 前端指定的目标环节；为空时按固定顺序进入下一环节
     */
    private void completeStepAndAdvance(InspectionTask task, String stepCode, String refTable,
                                        Long refId, String remark, String nextStep) {
        InspectionTaskStep step = getStep(task.getId(), stepCode);
        if (step != null) {
            step.setStepStatus(STEP_STATUS_DONE);
            step.setRefTable(refTable);
            step.setRefId(refId);
            step.setCompleteTime(LocalDateTime.now());
            step.setRemark(remark);
            if (step.getOperatorId() == null) step.setOperatorId(EntityUtils.getCurrentUserId());
            stepMapper.updateById(step);
        }
        if (task.getStartTime() == null) {
            task.setStartTime(LocalDateTime.now());
        }
        task.setTaskStatus(STATUS_RUN);
        String target = resolveTargetStep(task, stepCode, nextStep);
        if (target.equals(stepCode)) {
            // 前端要求停留在当前环节：只更新任务状态，避免把刚完成的步骤改回进行中
            task.setCurrentStep(stepCode);
            task.setCompleteTime(null);
            updateById(task);
            return;
        }
        advanceTo(task, target);
        if (!STEP_DONE.equals(target)) {
            markStepRunning(task.getId(), target);
        }
    }

    /**
     * 跳过指定环节并按前端目标或固定顺序流转
     *
     * @param task     当前任务
     * @param stepCode 本次跳过的环节
     * @param reason   跳过原因
     * @param nextStep 前端指定的目标环节；为空时按固定顺序进入下一环节
     */
    private void skipStepAndMove(InspectionTask task, String stepCode, String reason, String nextStep) {
        markStepSkipped(task.getId(), stepCode, reason);
        String target = StringUtils.hasText(nextStep)
                ? resolveTargetStep(task, stepCode, nextStep)
                : nextStep(stepCode);
        if (target.equals(stepCode)) {
            // 前端要求停留在当前环节：只更新任务状态，避免把已跳过步骤改回进行中
            task.setTaskStatus(STATUS_RUN);
            task.setCompleteTime(null);
            updateById(task);
            return;
        }
        advanceTo(task, target);
        if (!STEP_DONE.equals(target)) {
            markStepRunning(task.getId(), target);
        }
    }

    private String nextStep(String stepCode) {
        int index = STEP_ORDER.indexOf(stepCode);
        return index < 0 || index == STEP_ORDER.size() - 1 ? STEP_DONE : STEP_ORDER.get(index + 1);
    }

    /**
     * 解析办理后的目标环节
     * <p>
     * 前端未指定 nextStep 时按固定顺序进入下一环节；指定时校验环节合法性、禁止回退，
     * 并阻止跨过尚未办理的必办环节。返回当前环节表示前端要求停留在原环节。
     * </p>
     *
     * @param task     当前任务
     * @param stepCode 本次办理或跳过的环节
     * @param nextStep 前端指定的目标环节
     * @return 目标环节
     */
    private String resolveTargetStep(InspectionTask task, String stepCode, String nextStep) {
        if (!StringUtils.hasText(nextStep)) {
            return nextStep(stepCode);
        }
        String target = nextStep.trim().toUpperCase();
        if (!STEP_DONE.equals(target) && !STEP_ORDER.contains(target)) {
            throw new IllegalArgumentException("目标环节不合法：" + nextStep);
        }
        int currentIndex = STEP_ORDER.indexOf(task.getCurrentStep());
        if (currentIndex < 0) {
            currentIndex = Math.max(STEP_ORDER.indexOf(stepCode), 0);
        }
        int targetIndex = STEP_DONE.equals(target) ? STEP_ORDER.size() : STEP_ORDER.indexOf(target);
        if (targetIndex < currentIndex) {
            throw new IllegalArgumentException("不能回退到已完成环节："
                    + STEP_NAMES.getOrDefault(target, target));
        }
        if (targetIndex == currentIndex) {
            return target;
        }
        // 跨环节时不允许跨过必办但尚未办理的环节
        for (int i = currentIndex; i < targetIndex; i++) {
            String step = STEP_ORDER.get(i);
            if (step.equals(stepCode)) {
                continue;
            }
            InspectionTaskStep stepEntity = getStep(task.getId(), step);
            boolean terminal = stepEntity != null
                    && (STEP_STATUS_DONE.equals(stepEntity.getStepStatus())
                    || STEP_STATUS_SKIP.equals(stepEntity.getStepStatus()));
            if (!terminal && isRequiredStep(task, step)) {
                throw new IllegalArgumentException("环节 " + STEP_NAMES.get(step) + " 尚未办理，不能跳过");
            }
        }
        if (!STEP_DONE.equals(target)) {
            InspectionTaskStep targetStep = getStep(task.getId(), target);
            if (targetStep != null && (STEP_STATUS_DONE.equals(targetStep.getStepStatus())
                    || STEP_STATUS_SKIP.equals(targetStep.getStepStatus()))) {
                throw new IllegalArgumentException("环节 " + STEP_NAMES.get(target) + " 已办结，不能再次进入");
            }
        }
        return target;
    }

    /**
     * 判断环节是否为任务要求的必办环节
     */
    private boolean isRequiredStep(InspectionTask task, String stepCode) {
        if (STEP_RETENTION.equals(stepCode)) {
            return task.getRetentionRequired() != null && task.getRetentionRequired() == 1;
        }
        if (STEP_DESTRUCTION.equals(stepCode)) {
            return task.getDestructionRequired() != null && task.getDestructionRequired() == 1;
        }
        return true;
    }

    private void advanceTo(InspectionTask task, String stepCode) {
        task.setCurrentStep(stepCode);
        if (STEP_DONE.equals(stepCode)) {
            task.setTaskStatus(STATUS_DONE);
            task.setCompleteTime(LocalDateTime.now());
        } else {
            task.setTaskStatus(STATUS_RUN);
            task.setCompleteTime(null);
        }
        // 目标环节之前的待办理环节记为已跳过，保证详情六步状态一致
        markPendingStepsSkipped(task.getId(), stepCode, "流程推进，未办理环节自动跳过");
        updateById(task);
    }

    private void markStepRunning(Long taskId, String stepCode) {
        InspectionTaskStep step = getStep(taskId, stepCode);
        if (step == null) return;
        step.setStepStatus(STEP_STATUS_RUN);
        step.setStartTime(LocalDateTime.now());
        if (step.getOperatorId() == null) step.setOperatorId(EntityUtils.getCurrentUserId());
        stepMapper.updateById(step);
    }

    private void markStepSkipped(Long taskId, String stepCode, String reason) {
        InspectionTaskStep step = getStep(taskId, stepCode);
        if (step == null) return;
        step.setStepStatus(STEP_STATUS_SKIP);
        step.setSkipReason(reason);
        step.setCompleteTime(LocalDateTime.now());
        stepMapper.updateById(step);
    }

    /**
     * 将目标环节之前仍为待办理的环节标记为已跳过
     *
     * @param taskId     任务ID
     * @param targetStep 目标环节
     * @param reason     跳过原因
     */
    private void markPendingStepsSkipped(Long taskId, String targetStep, String reason) {
        int targetIndex = STEP_DONE.equals(targetStep)
                ? STEP_ORDER.size() : STEP_ORDER.indexOf(targetStep);
        for (InspectionTaskStep step : listSteps(taskId)) {
            int index = STEP_ORDER.indexOf(step.getStepCode());
            if (index >= 0 && index < targetIndex && STEP_STATUS_WAIT.equals(step.getStepStatus())) {
                markStepSkipped(taskId, step.getStepCode(), reason);
            }
        }
    }

    private InspectionTaskStep getStep(Long taskId, String stepCode) {
        return stepMapper.selectOne(new QueryWrapper<InspectionTaskStep>()
                .eq("task_id", taskId)
                .eq("step_code", stepCode)
                .last("LIMIT 1"));
    }

    private List<InspectionTaskStep> listSteps(Long taskId) {
        return stepMapper.selectList(new QueryWrapper<InspectionTaskStep>()
                .eq("task_id", taskId)
                .orderByAsc("id"));
    }

    /**
     * 初始化任务六步记录（全部待办理）
     */
    private void createTaskSteps(Long taskId) {
        for (String step : STEP_ORDER) {
            InspectionTaskStep taskStep = new InspectionTaskStep();
            taskStep.setTaskId(taskId);
            taskStep.setStepCode(step);
            taskStep.setStepStatus(STEP_STATUS_WAIT);
            taskStep.setIsDeleted(0);
            taskStep.setVersion(1);
            stepMapper.insert(taskStep);
        }
    }

    private void syncFiles(String stepCode, Long bizId, List<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return;
        }
        BusinessFileSyncDto dto = new BusinessFileSyncDto();
        dto.setBizType(STEP_BIZ_TYPES.get(stepCode));
        dto.setBizId(bizId);
        dto.setFileKind("DEFAULT");
        dto.setFileIds(fileIds);
        businessFileService.sync(dto);
    }

    private String generateTaskCode() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String prefix = "JYRW-" + date + "-";
        String max = jdbcTemplate.queryForObject(
                "SELECT MAX(task_code) FROM inspection_task WHERE task_code LIKE ?", String.class, prefix + "%");
        int next = 1;
        if (StringUtils.hasText(max) && max.length() >= prefix.length() + 3) {
            try {
                next = Integer.parseInt(max.substring(max.length() - 3)) + 1;
            } catch (NumberFormatException ignored) {
                // 保持默认序号
            }
        }
        return prefix + String.format("%03d", next);
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    // endregion
}
