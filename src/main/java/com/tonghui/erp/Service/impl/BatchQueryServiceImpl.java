package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tonghui.erp.Common.Constants.ProcessExecutionStatus;
import com.tonghui.erp.Common.Dto.QualityPages.BatchContext;
import com.tonghui.erp.Common.utils.AcceptanceStatusPolicy;
import com.tonghui.erp.Data.Entity.AcceptanceDetail;
import com.tonghui.erp.Data.Entity.AcceptanceOrder;
import com.tonghui.erp.Data.Entity.DeviationRecord;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.Material;
import com.tonghui.erp.Data.Entity.MaterialRequisitionSlip;
import com.tonghui.erp.Data.Entity.MaterialRequisitionSlipDetail;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.ProcessType;
import com.tonghui.erp.Data.Entity.ProductionPick;
import com.tonghui.erp.Data.Entity.ProductionPickDetail;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.PurchaseOrderItems;
import com.tonghui.erp.Data.Entity.PurchaseOrders;
import com.tonghui.erp.Data.Entity.ReleaseReview;
import com.tonghui.erp.Data.Entity.ReturnOrder;
import com.tonghui.erp.Data.Entity.ReturnOrderDetail;
import com.tonghui.erp.Data.Entity.RoomInfo;
import com.tonghui.erp.Data.Entity.SalesOrder;
import com.tonghui.erp.Data.Entity.SamplingRecord;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.StockInDetail;
import com.tonghui.erp.Data.Entity.StockOut;
import com.tonghui.erp.Data.Entity.StockOutDetail;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessCheck;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.mapper.AcceptanceDetailMapper;
import com.tonghui.erp.Data.mapper.MaterialMapper;
import com.tonghui.erp.Data.mapper.MaterialRequisitionSlipDetailMapper;
import com.tonghui.erp.Data.mapper.MaterialRequisitionSlipMapper;
import com.tonghui.erp.Data.mapper.ProductionPickDetailMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.ReturnOrderDetailMapper;
import com.tonghui.erp.Data.mapper.StockInDetailMapper;
import com.tonghui.erp.Data.mapper.StockOutDetailMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessCheckMapper;
import com.tonghui.erp.Service.AcceptanceOrderService;
import com.tonghui.erp.Service.BatchQueryService;
import com.tonghui.erp.Service.DeviationRecordService;
import com.tonghui.erp.Service.InspectionRecordService;
import com.tonghui.erp.Service.InspectionRequestService;
import com.tonghui.erp.Service.InspectionTaskService;
import com.tonghui.erp.Service.PreparationProcessTemplateService;
import com.tonghui.erp.Service.PreparationService;
import com.tonghui.erp.Service.ProcessTypeService;
import com.tonghui.erp.Service.ProductionPickService;
import com.tonghui.erp.Service.ProductionPlanService;
import com.tonghui.erp.Service.PurchaseOrderItemsService;
import com.tonghui.erp.Service.PurchaseOrdersService;
import com.tonghui.erp.Service.ReleaseReviewService;
import com.tonghui.erp.Service.ReturnOrderService;
import com.tonghui.erp.Service.RoomInfoService;
import com.tonghui.erp.Service.SalesOrderService;
import com.tonghui.erp.Service.SamplingRecordService;
import com.tonghui.erp.Service.StockInService;
import com.tonghui.erp.Service.StockOutService;
import com.tonghui.erp.Service.WorkOrderProcessExecutionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 批次聚合查询服务实现
 */
@Service
public class BatchQueryServiceImpl implements BatchQueryService {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private ProductionPlanService productionPlanService;
    @Autowired
    private PreparationService preparationService;
    @Autowired
    private PurchaseOrdersService purchaseOrdersService;
    @Autowired
    private PurchaseOrderItemsService purchaseOrderItemsService;
    @Autowired
    private MaterialRequisitionSlipMapper materialRequisitionSlipMapper;
    @Autowired
    private MaterialRequisitionSlipDetailMapper materialRequisitionSlipDetailMapper;
    @Autowired
    private AcceptanceOrderService acceptanceOrderService;
    @Autowired
    private AcceptanceDetailMapper acceptanceDetailMapper;
    @Autowired
    private ProductionPickService productionPickService;
    @Autowired
    private ProductionPickDetailMapper productionPickDetailMapper;
    @Autowired
    private MaterialMapper materialMapper;
    @Autowired
    private ReturnOrderService returnOrderService;
    @Autowired
    private ReturnOrderDetailMapper returnOrderDetailMapper;
    @Autowired
    private StockInService stockInService;
    @Autowired
    private StockInDetailMapper stockInDetailMapper;
    @Autowired
    private StockOutService stockOutService;
    @Autowired
    private StockOutDetailMapper stockOutDetailMapper;
    @Autowired
    private ProductionUnitMapper productionUnitMapper;
    @Autowired
    private InspectionRequestService inspectionRequestService;
    @Autowired
    private InspectionTaskService inspectionTaskService;
    @Autowired
    private SamplingRecordService samplingRecordService;
    @Autowired
    private InspectionRecordService inspectionRecordService;
    @Autowired
    private ReleaseReviewService releaseReviewService;
    @Autowired
    private SalesOrderService salesOrderService;
    @Autowired
    private DeviationRecordService deviationRecordService;
    @Autowired
    private WorkOrderProcessExecutionService workOrderProcessExecutionService;
    @Autowired
    private WorkOrderProcessCheckMapper workOrderProcessCheckMapper;
    @Autowired
    private PreparationProcessTemplateService preparationProcessTemplateService;
    @Autowired
    private ProcessTypeService processTypeService;
    @Autowired
    private RoomInfoService roomInfoService;

    // endregion

    @Override
    public List<BatchContext> loadAll(List<WorkOrder> workOrders) {
        if (workOrders == null || workOrders.isEmpty()) {
            return Collections.emptyList();
        }
        return workOrders.stream().map(this::load).collect(Collectors.toList());
    }

    @Override
    public BatchContext loadByPlan(ProductionPlan plan) {
        BatchContext ctx = new BatchContext();
        ctx.setPlan(plan);
        if (plan == null) {
            return ctx;
        }
        Preparation preparation = plan.getPreparationId() == null ? null : preparationService.getById(plan.getPreparationId());
        ctx.setPreparation(preparation);

        // 同 load：三元分支含基本类型 long 时会把 null 拆箱，计划ID为空直接赋 null
        Long planId = null;
        if (plan.getId() != null) {
            planId = plan.getId().longValue();
        }
        String planNumber = plan.getPlanNumber();

        // 未下达工单的计划仍需展示采购、验收入库节点
        loadPurchases(ctx, planId, planNumber);
        loadHospitalRequisitions(ctx, planId, planNumber);
        loadAcceptances(ctx, null, planNumber);
        loadMaterialStockIns(ctx, planNumber);
        loadProductionUnits(ctx);
        return ctx;
    }

    @Override
    public BatchContext load(WorkOrder workOrder) {
        BatchContext ctx = new BatchContext();
        ctx.setWorkOrder(workOrder);
        if (workOrder == null) {
            return ctx;
        }

        // 生产计划 / 制剂
        ProductionPlan plan = workOrder.getPlanId() == null ? null : productionPlanService.getById(workOrder.getPlanId());
        ctx.setPlan(plan);
        Preparation preparation = workOrder.getPreparationId() == null ? null
                : preparationService.getById(workOrder.getPreparationId());
        if (preparation == null && StringUtils.hasText(workOrder.getPreparationCode())) {
            preparation = preparationService.getOne(new QueryWrapper<Preparation>()
                    .eq("preparation_code", workOrder.getPreparationCode())
                    .last("LIMIT 1"), false);
        }
        ctx.setPreparation(preparation);

        String planNumber = plan == null ? workOrder.getPlanNumber() : plan.getPlanNumber();
        // 不能写成三元表达式：分支含基本类型 long 时会把另一支的 null 强制拆箱导致空指针
        Long planId = workOrder.getPlanId();
        if (plan != null && plan.getId() != null) {
            planId = plan.getId().longValue();
        }

        // 采购与明细
        loadPurchases(ctx, planId, planNumber);
        // 医院领料（与采购同级展示）
        loadHospitalRequisitions(ctx, planId, planNumber);

        // 验收
        loadAcceptances(ctx, workOrder.getWorkOrderCode(), planNumber);

        // 物料入库（验收合格自动生成或按计划直接入库，不含成品入库）
        loadMaterialStockIns(ctx, planNumber);

        // 领料：已作废领料单不参与批次统计
        List<ProductionPick> picks = productionPickService.list(new QueryWrapper<ProductionPick>()
                        .eq("work_order_id", workOrder.getWorkOrderId())).stream()
                .filter(pick -> !isVoided(pick.getStatus()))
                .collect(Collectors.toList());
        ctx.setPicks(picks);
        if (!picks.isEmpty()) {
            List<Long> ids = picks.stream().map(ProductionPick::getId).collect(Collectors.toList());
            ctx.setPickDetails(productionPickDetailMapper.selectList(new QueryWrapper<ProductionPickDetail>()
                            .in("pick_id", ids))
                    .stream().collect(Collectors.groupingBy(ProductionPickDetail::getPickId)));
        }

        // 退库（仅展示已完成的退库单，草稿未归库存、已取消已回滚）
        if (StringUtils.hasText(planNumber)) {
            ctx.setReturns(returnOrderService.list(new QueryWrapper<ReturnOrder>()
                    .eq("production_plan_no", planNumber)
                    .and(w -> w.eq("status", "已完成").or().isNull("status"))));
        }

        // 成品入库
        loadFinishedStockIns(ctx, workOrder.getWorkOrderId());

        // 生产领料出库
        loadMaterialStockOuts(ctx, planId, planNumber);

        // 成品出库（销售台账/批号关联）
        loadFinishedStockOuts(ctx, workOrder);

        // 出入库单据涉及的仓库名称（产品信息汇总单据表头/明细展示）
        loadProductionUnits(ctx);

        // 检验
        ctx.setRequests(inspectionRequestService.list(new QueryWrapper<InspectionRequest>()
                .eq("work_order_id", workOrder.getWorkOrderId())));
        // 取样记录：以工单归属（work_order_id）为准；迁移前的历史记录按本工单检验任务
        // 关联或「批号+品种」兜底。批号在不同品种间可重复，不能单独作为批次归属条件
        List<Long> taskSamplingIds = inspectionTaskService.list(new QueryWrapper<InspectionTask>()
                        .select("sampling_ref_id")
                        .eq("work_order_id", workOrder.getWorkOrderId())
                        .isNotNull("sampling_ref_id"))
                .stream()
                .map(InspectionTask::getSamplingRefId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        boolean hasBatchNo = StringUtils.hasText(workOrder.getBatchNumber());
        boolean hasPreparationName = StringUtils.hasText(workOrder.getPreparationName());
        QueryWrapper<SamplingRecord> samplingWrapper = new QueryWrapper<>();
        samplingWrapper.and(w -> {
            w.eq("work_order_id", workOrder.getWorkOrderId());
            if (!taskSamplingIds.isEmpty()) {
                w.or(legacyTask -> legacyTask.isNull("work_order_id").in("id", taskSamplingIds));
            }
            if (hasBatchNo && hasPreparationName) {
                w.or(legacyBatch -> legacyBatch.isNull("work_order_id")
                        .eq("batch_no", workOrder.getBatchNumber())
                        .eq("object_name", workOrder.getPreparationName()));
            }
        });
        samplingWrapper.orderByDesc("created_time", "id");
        ctx.setSamplings(samplingRecordService.list(samplingWrapper));
        ctx.setInspections(inspectionRecordService.list(new QueryWrapper<InspectionRecord>()
                .eq("work_order_id", workOrder.getWorkOrderId())
                .orderByDesc("created_time", "id")));

        // 放行
        ctx.setRelease(releaseReviewService.getOne(new QueryWrapper<ReleaseReview>()
                .eq("work_order_id", workOrder.getWorkOrderId())
                .orderByDesc("review_time", "id")
                .last("LIMIT 1"), false));

        // 偏差
        ctx.setDeviations(deviationRecordService.list(new QueryWrapper<DeviationRecord>()
                .eq("work_order_id", workOrder.getWorkOrderId())));

        // 工序执行（状态按开始/结束时间重算，避免历史数据状态未回写导致审核放行显示错误）
        List<WorkOrderProcessExecution> executions = workOrderProcessExecutionService.list(
                new QueryWrapper<WorkOrderProcessExecution>()
                        .eq("work_order_id", workOrder.getWorkOrderId())
                        .orderByAsc("step_order", "id"));
        executions.forEach(execution -> execution.setStatus(ProcessExecutionStatus.resolve(
                execution.getStartTime(), execution.getEndTime())));
        ctx.setExecutions(executions);
        ctx.setProcessChecks(workOrderProcessCheckMapper.selectList(new QueryWrapper<WorkOrderProcessCheck>()
                .eq("work_order_id", workOrder.getWorkOrderId())));

        // 工序要求：品种工序模板优先，process_type 描述兜底
        Map<Long, String> requirements = new HashMap<>();
        List<ProcessType> processTypes = processTypeService.list();
        Map<Integer, String> processDesc = processTypes.stream()
                .collect(Collectors.toMap(ProcessType::getProcessId,
                        p -> p.getProcessDescription() == null ? "" : p.getProcessDescription(), (a, b) -> a));
        Map<Long, String> processNames = processTypes.stream()
                .collect(Collectors.toMap(p -> p.getProcessId().longValue(),
                        p -> p.getProcessName() == null ? "" : p.getProcessName(), (a, b) -> a));
        ctx.setProcessNames(processNames);
        if (preparation != null) {
            List<PreparationProcessTemplate> templates = preparationProcessTemplateService.list(
                    new QueryWrapper<PreparationProcessTemplate>()
                            .eq("preparation_id", preparation.getPreparationId())
                            .orderByAsc("step_order"));
            for (PreparationProcessTemplate template : templates) {
                String requirement = StringUtils.hasText(template.getKeyProcessParams())
                        ? template.getKeyProcessParams() : processDesc.get(template.getProcessTypeId() == null ? null : template.getProcessTypeId().intValue());
                if (template.getProcessTypeId() != null) {
                    requirements.put(template.getProcessTypeId(), requirement);
                }
            }
        }
        ctx.setProcessRequirements(requirements);

        // 房间
        Set<Integer> roomIds = executions.stream().map(WorkOrderProcessExecution::getRoomId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!roomIds.isEmpty()) {
            ctx.setRooms(roomInfoService.listByIds(roomIds).stream()
                    .collect(Collectors.toMap(RoomInfo::getRoomId, r -> r, (a, b) -> a)));
        }
        return ctx;
    }

    // region 数据加载辅助
    // ===================================
    // 数据加载辅助
    // ===================================

    /**
     * 加载采购订单及明细
     *
     * @param ctx        批次上下文
     * @param planId     生产计划ID
     * @param planNumber 生产计划编号
     */
    private void loadPurchases(BatchContext ctx, Long planId, String planNumber) {
        if (planId == null && !StringUtils.hasText(planNumber)) {
            return;
        }
        QueryWrapper<PurchaseOrders> wrapper = new QueryWrapper<>();
        if (planId != null && StringUtils.hasText(planNumber)) {
            // 历史采购单可能只写了计划编号、未写计划ID，两者取并集避免漏单
            wrapper.and(w -> w.eq("production_plan_id", planId).or().eq("production_plan_code", planNumber));
        } else if (planId != null) {
            wrapper.eq("production_plan_id", planId);
        } else {
            wrapper.eq("production_plan_code", planNumber);
        }
        // 已作废采购单不参与批次统计（列表、附件完整性均不计入）
        List<PurchaseOrders> purchases = purchaseOrdersService.list(wrapper).stream()
                .filter(purchase -> !isVoided(purchase.getStatus()))
                .collect(Collectors.toList());
        ctx.setPurchases(purchases);
        if (purchases.isEmpty()) {
            return;
        }
        List<Long> ids = purchases.stream().map(PurchaseOrders::getId).collect(Collectors.toList());
        List<PurchaseOrderItems> items = purchaseOrderItemsService.list(
                new QueryWrapper<PurchaseOrderItems>().in("order_id", ids));
        ctx.setPurchaseItems(items.stream().collect(Collectors.groupingBy(PurchaseOrderItems::getOrderId)));
        loadPurchaseMaterialNames(ctx, items);
    }

    /**
     * 加载医院领料单及明细（制剂室向医院药剂科领料，与采购同级展示）
     *
     * @param ctx        批次上下文
     * @param planId     生产计划ID
     * @param planNumber 生产计划编号
     */
    private void loadHospitalRequisitions(BatchContext ctx, Long planId, String planNumber) {
        if (planId == null && !StringUtils.hasText(planNumber)) {
            return;
        }
        QueryWrapper<MaterialRequisitionSlip> wrapper = new QueryWrapper<>();
        if (planId != null && StringUtils.hasText(planNumber)) {
            // 历史领料单可能只写了计划编号、未写计划ID，两者取并集避免漏单
            wrapper.and(w -> w.eq("production_plan_id", planId).or().eq("production_plan_code", planNumber));
        } else if (planId != null) {
            wrapper.eq("production_plan_id", planId);
        } else {
            wrapper.eq("production_plan_code", planNumber);
        }
        // 已作废领料单不参与批次统计
        List<MaterialRequisitionSlip> slips = materialRequisitionSlipMapper.selectList(wrapper).stream()
                .filter(slip -> !isVoided(slip.getStatus()))
                .collect(Collectors.toList());
        ctx.setHospitalRequisitions(slips);
        if (slips.isEmpty()) {
            return;
        }
        List<Long> ids = slips.stream().map(MaterialRequisitionSlip::getId).collect(Collectors.toList());
        ctx.setHospitalRequisitionDetails(materialRequisitionSlipDetailMapper.selectList(
                        new QueryWrapper<MaterialRequisitionSlipDetail>().in("slip_id", ids))
                .stream().collect(Collectors.groupingBy(MaterialRequisitionSlipDetail::getSlipId)));
    }

    /**
     * 加载采购明细的物料主数据名称
     * <p>
     * 采购明细的 product_name 可能存的是物料分类，真实名称以物料主数据为准，
     * 缺失时再回退 raw_material_name / product_name。
     * </p>
     *
     * @param ctx   批次上下文
     * @param items 采购明细
     */
    private void loadPurchaseMaterialNames(BatchContext ctx, List<PurchaseOrderItems> items) {
        List<Long> materialIds = items.stream()
                .map(PurchaseOrderItems::getMaterialId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (materialIds.isEmpty()) {
            return;
        }
        List<Material> materials = materialMapper.selectList(new QueryWrapper<Material>()
                .in("material_id", materialIds));
        ctx.setPurchaseMaterialNames(materials.stream()
                .filter(material -> StringUtils.hasText(material.getMaterialName()))
                .collect(Collectors.toMap(Material::getMaterialId, Material::getMaterialName, (a, b) -> a)));
        ctx.setPurchaseMaterialCategories(materials.stream()
                .filter(material -> StringUtils.hasText(material.getCategoryName()))
                .collect(Collectors.toMap(Material::getMaterialId, Material::getCategoryName, (a, b) -> a)));
    }

    /**
     * 加载验收单
     * <p>按工单编号/生产计划编号优先匹配，未命中时回退按采购单号匹配；
     * 加载完成后过滤掉已作废验收单，避免作废单出现在审核放行的验收单列表与文件完整性统计中。</p>
     *
     * @param ctx           批次上下文
     * @param workOrderCode 工单编号（可空）
     * @param planNumber    生产计划编号（可空）
     */
    private void loadAcceptances(BatchContext ctx, String workOrderCode, String planNumber) {
        List<AcceptanceOrder> acceptances = new ArrayList<>();
        if (StringUtils.hasText(workOrderCode) || StringUtils.hasText(planNumber)) {
            QueryWrapper<AcceptanceOrder> wrapper = new QueryWrapper<>();
            wrapper.and(w -> {
                if (StringUtils.hasText(workOrderCode)) {
                    w.eq("work_order_code", workOrderCode);
                }
                if (StringUtils.hasText(planNumber)) {
                    if (StringUtils.hasText(workOrderCode)) {
                        w.or();
                    }
                    w.eq("plan_code", planNumber);
                }
            });
            acceptances = acceptanceOrderService.list(wrapper);
        }
        if (acceptances.isEmpty() && !ctx.getPurchases().isEmpty()) {
            List<String> purchaseNumbers = ctx.getPurchases().stream()
                    .map(PurchaseOrders::getPurchaseNumber)
                    .filter(StringUtils::hasText)
                    .distinct()
                    .collect(Collectors.toList());
            if (!purchaseNumbers.isEmpty()) {
                acceptances = acceptanceOrderService.list(new QueryWrapper<AcceptanceOrder>()
                        .in("purchase_number", purchaseNumbers));
            }
        }
        // 已作废验收单不再参与批次聚合：审核放行的验收单列表、文件完整性统计均不应把作废单计入
        ctx.setAcceptances(acceptances.stream()
                .filter(acceptance -> !AcceptanceStatusPolicy.MAIN_VOIDED.equals(acceptance.getStatus()))
                .collect(Collectors.toList()));
    }

    /**
     * 加载验收单明细
     * <p>按验收单ID批量查询，供审核放行页「验收单表单」展示物料、批号、数量与检查结论。</p>
     *
     * @param ctx 批次上下文
     */
    private void loadAcceptanceDetails(BatchContext ctx) {
        if (ctx.getAcceptances().isEmpty()) {
            return;
        }
        List<Long> acceptanceIds = ctx.getAcceptances().stream()
                .map(AcceptanceOrder::getAcceptanceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        if (acceptanceIds.isEmpty()) {
            return;
        }
        ctx.setAcceptanceDetails(acceptanceDetailMapper.selectList(new QueryWrapper<AcceptanceDetail>()
                        .in("acceptance_id", acceptanceIds))
                .stream().collect(Collectors.groupingBy(AcceptanceDetail::getAcceptanceId)));
    }

    /**
     * 加载批次表单详情补充数据
     * <p>仅在打开批次详情时调用，避免列表场景为每个批次增加明细查询。</p>
     *
     * @param ctx 批次上下文
     */
    @Override
    public void loadDetail(BatchContext ctx) {
        if (ctx == null) {
            return;
        }
        if (ctx.getAcceptanceDetails() == null) {
            loadAcceptanceDetails(ctx);
        }
        if (ctx.getReturnDetails() == null) {
            loadReturnDetails(ctx);
        }
        if (ctx.getWorkOrder() != null) {
            ctx.setInspectionTasks(inspectionTaskService.list(new QueryWrapper<InspectionTask>()
                    .eq("work_order_id", ctx.getWorkOrder().getWorkOrderId())));
        }
    }

    /**
     * 加载退库单明细
     *
     * @param ctx 批次上下文
     */
    private void loadReturnDetails(BatchContext ctx) {
        if (ctx.getReturns() == null || ctx.getReturns().isEmpty()) {
            ctx.setReturnDetails(Collections.emptyMap());
            return;
        }
        List<Long> returnIds = ctx.getReturns().stream()
                .map(ReturnOrder::getId).filter(Objects::nonNull).collect(Collectors.toList());
        if (returnIds.isEmpty()) {
            ctx.setReturnDetails(Collections.emptyMap());
            return;
        }
        ctx.setReturnDetails(returnOrderDetailMapper.selectList(new QueryWrapper<ReturnOrderDetail>()
                        .in("return_order_id", returnIds))
                .stream().collect(Collectors.groupingBy(ReturnOrderDetail::getReturnOrderId)));
    }

    /**
     * 加载物料入库单及明细
     * <p>
     * 优先按验收单号关联（验收合格自动生成的入库单），其次按计划编号回退；
     * 显式排除成品入库，避免与成品入库节点混用。
     * </p>
     *
     * @param ctx        批次上下文
     * @param planNumber 生产计划编号
     */
    private void loadMaterialStockIns(BatchContext ctx, String planNumber) {
        Map<Long, StockIn> result = new LinkedHashMap<>();
        List<String> acceptanceCodes = ctx.getAcceptances().stream()
                .map(AcceptanceOrder::getAcceptanceCode)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (!acceptanceCodes.isEmpty()) {
            stockInService.list(new QueryWrapper<StockIn>()
                            .in("related_order", acceptanceCodes)
                            .and(w -> w.ne("in_type", "成品入库").or().isNull("in_type")))
                    .forEach(stockIn -> result.put(stockIn.getInId(), stockIn));
        }
        if (StringUtils.hasText(planNumber)) {
            stockInService.list(new QueryWrapper<StockIn>()
                            .eq("plan_number", planNumber)
                            .and(w -> w.in("in_type", "采购入库", "直接入库", "领料入库").or().isNull("in_type")))
                    .forEach(stockIn -> result.put(stockIn.getInId(), stockIn));
        }
        List<StockIn> stockIns = new ArrayList<>(result.values());
        stockIns.sort(Comparator.comparing(StockIn::getInDate,
                Comparator.nullsLast(Comparator.naturalOrder())));
        ctx.setMaterialStockIns(stockIns);
        if (!stockIns.isEmpty()) {
            List<Long> ids = stockIns.stream().map(StockIn::getInId).collect(Collectors.toList());
            ctx.setMaterialStockInDetails(stockInDetailMapper.selectList(new QueryWrapper<StockInDetail>()
                            .in("in_id", ids))
                    .stream().collect(Collectors.groupingBy(StockInDetail::getInId)));
        }
    }

    /**
     * 加载成品入库单及明细
     *
     * @param ctx         批次上下文
     * @param workOrderId 工单ID
     */
    private void loadFinishedStockIns(BatchContext ctx, Long workOrderId) {
        List<StockIn> stockIns = stockInService.list(new QueryWrapper<StockIn>()
                .eq("work_order_id", workOrderId)
                .and(w -> w.eq("in_type", "成品入库").or().isNull("in_type"))
                .orderByAsc("in_date", "in_id"));
        ctx.setStockIns(stockIns);
        if (!stockIns.isEmpty()) {
            List<Long> ids = stockIns.stream().map(StockIn::getInId).collect(Collectors.toList());
            List<StockInDetail> details = stockInDetailMapper.selectList(new QueryWrapper<StockInDetail>()
                    .in("in_id", ids));
            ctx.setStockInDetails(details.stream().collect(Collectors.groupingBy(StockInDetail::getInId)));
            loadPreparationSpecs(ctx, details.stream()
                    .map(StockInDetail::getItemId)
                    .collect(Collectors.toList()));
        }
    }

    /**
     * 加载成品出入库明细对应的制剂规格
     * <p>
     * 成品入库/出库明细的 item_id 指向制剂主数据，按制剂ID批量查询规格，
     * 避免产品信息汇总逐行查询；已有结果只补充不覆盖。
     * </p>
     *
     * @param ctx     批次上下文
     * @param itemIds 明细物品ID（制剂ID）
     */
    private void loadPreparationSpecs(BatchContext ctx, List<Long> itemIds) {
        List<Long> preparationIds = itemIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (preparationIds.isEmpty()) {
            return;
        }
        Map<Long, String> specs = ctx.getPreparationSpecs() == null
                ? new HashMap<>() : new HashMap<>(ctx.getPreparationSpecs());
        preparationService.listByIds(preparationIds).stream()
                .filter(preparation -> StringUtils.hasText(preparation.getSpec()))
                .forEach(preparation -> specs.putIfAbsent(preparation.getPreparationId(), preparation.getSpec()));
        ctx.setPreparationSpecs(specs);
    }

    /**
     * 加载生产领料出库单及明细
     *
     * @param ctx        批次上下文
     * @param planId     生产计划ID
     * @param planNumber 生产计划编号
     */
    private void loadMaterialStockOuts(BatchContext ctx, Long planId, String planNumber) {
        Map<Long, StockOut> result = new LinkedHashMap<>();
        List<Long> pickOutIds = ctx.getPicks().stream()
                .map(ProductionPick::getStockOutId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (!pickOutIds.isEmpty()) {
            stockOutService.listByIds(pickOutIds)
                    .forEach(stockOut -> result.put(stockOut.getOutId(), stockOut));
        }
        List<String> pickCodes = ctx.getPicks().stream()
                .map(ProductionPick::getPickCode)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (!pickCodes.isEmpty() && (planId != null || StringUtils.hasText(planNumber))) {
            QueryWrapper<StockOut> wrapper = new QueryWrapper<StockOut>()
                    .in("out_type", "生产领料出库", "production")
                    .in("related_order", pickCodes);
            if (planId != null && StringUtils.hasText(planNumber)) {
                // 历史出库单可能只写了计划编号、未写计划ID，两者取并集避免漏单
                wrapper.and(w -> w.eq("plan_id", planId).or().eq("plan_number", planNumber));
            } else if (planId != null) {
                wrapper.eq("plan_id", planId);
            } else {
                wrapper.eq("plan_number", planNumber);
            }
            stockOutService.list(wrapper)
                    .forEach(stockOut -> result.put(stockOut.getOutId(), stockOut));
        }
        List<StockOut> stockOuts = new ArrayList<>(result.values());
        stockOuts.sort(Comparator.comparing(StockOut::getOutDate,
                Comparator.nullsLast(Comparator.naturalOrder())));
        ctx.setMaterialStockOuts(stockOuts);
        if (!stockOuts.isEmpty()) {
            List<Long> ids = stockOuts.stream().map(StockOut::getOutId).collect(Collectors.toList());
            ctx.setMaterialStockOutDetails(stockOutDetailMapper.selectList(new QueryWrapper<StockOutDetail>()
                            .in("out_id", ids))
                    .stream().collect(Collectors.groupingBy(StockOutDetail::getOutId)));
        }
    }

    /**
     * 加载成品出库单及明细
     * <p>
     * 关联顺序：销售台账（制剂编码 + 批号）→ 销售单号；工单号手工关联；
     * 批号明细兜底。不按生产计划关联，避免同一计划多批次时出库单被重复归属。
     * </p>
     *
     * @param ctx       批次上下文
     * @param workOrder 工单
     */
    private void loadFinishedStockOuts(BatchContext ctx, WorkOrder workOrder) {
        Map<Long, StockOut> result = new LinkedHashMap<>();

        // 1. 销售台账关联：同一制剂的同一批号可能对应多张销售台账（已作废台账不参与统计）
        List<SalesOrder> salesOrders = new ArrayList<>();
        if (StringUtils.hasText(workOrder.getPreparationCode())
                && StringUtils.hasText(workOrder.getBatchNumber())) {
            salesOrders = salesOrderService.list(new QueryWrapper<SalesOrder>()
                            .eq("preparation_code", workOrder.getPreparationCode())
                            .eq("batch_number", workOrder.getBatchNumber())).stream()
                    .filter(salesOrder -> !isVoided(salesOrder.getStatus()))
                    .collect(Collectors.toList());
        }
        ctx.setSalesOrders(salesOrders);
        List<String> salesOrderCodes = salesOrders.stream()
                .map(SalesOrder::getSalesOrderCode)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (!salesOrderCodes.isEmpty()) {
            stockOutService.list(finishedOutWrapper().in("related_order", salesOrderCodes))
                    .forEach(stockOut -> result.put(stockOut.getOutId(), stockOut));
        }

        // 2. 手工出库单直接关联工单号
        if (StringUtils.hasText(workOrder.getWorkOrderCode())) {
            stockOutService.list(finishedOutWrapper().eq("related_order", workOrder.getWorkOrderCode()))
                    .forEach(stockOut -> result.put(stockOut.getOutId(), stockOut));
        }

        // 3. 批号明细兜底（含制剂编码限定，避免与物料批号混淆）
        if (StringUtils.hasText(workOrder.getBatchNumber())) {
            QueryWrapper<StockOutDetail> detailWrapper = new QueryWrapper<StockOutDetail>()
                    .eq("batch_number", workOrder.getBatchNumber());
            if (StringUtils.hasText(workOrder.getPreparationCode())) {
                detailWrapper.eq("item_code", workOrder.getPreparationCode());
            }
            List<Long> outIds = stockOutDetailMapper.selectList(detailWrapper).stream()
                    .map(StockOutDetail::getOutId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList());
            if (!outIds.isEmpty()) {
                stockOutService.list(finishedOutWrapper().in("out_id", outIds))
                        .forEach(stockOut -> result.put(stockOut.getOutId(), stockOut));
            }
        }

        List<StockOut> stockOuts = new ArrayList<>(result.values());
        stockOuts.sort(Comparator.comparing(StockOut::getOutDate,
                Comparator.nullsLast(Comparator.naturalOrder())));
        ctx.setStockOuts(stockOuts);
        if (!stockOuts.isEmpty()) {
            List<Long> ids = stockOuts.stream().map(StockOut::getOutId).collect(Collectors.toList());
            List<StockOutDetail> details = stockOutDetailMapper.selectList(new QueryWrapper<StockOutDetail>()
                    .in("out_id", ids));
            ctx.setStockOutDetails(details.stream().collect(Collectors.groupingBy(StockOutDetail::getOutId)));
            loadPreparationSpecs(ctx, details.stream()
                    .map(StockOutDetail::getItemId)
                    .collect(Collectors.toList()));
        }
    }

    /**
     * 成品出库查询条件：兼容历史“成品出库”与现行“销售出库”，并容纳未写类型的旧数据
     *
     * @return 出库单查询条件
     */
    private QueryWrapper<StockOut> finishedOutWrapper() {
        QueryWrapper<StockOut> wrapper = new QueryWrapper<>();
        wrapper.and(w -> w.in("out_type", "销售出库", "成品出库").or().isNull("out_type"));
        return wrapper;
    }

    /**
     * 加载出入库单据涉及的仓库名称
     * <p>
     * 入库单、出库单的表头与明细都可能跨仓库，统一收集生产单位ID后一次查询，
     * 供产品信息汇总展示“入到哪个仓库/从哪个仓库出/退到哪个仓库”。
     * 无出入库单据时不查询。
     * </p>
     *
     * @param ctx 批次上下文
     */
    private void loadProductionUnits(BatchContext ctx) {
        Set<Long> unitIds = new HashSet<>();
        collectInboundUnitIds(ctx.getStockIns(), ctx.getStockInDetails(), unitIds);
        collectInboundUnitIds(ctx.getMaterialStockIns(), ctx.getMaterialStockInDetails(), unitIds);
        collectOutboundUnitIds(ctx.getStockOuts(), ctx.getStockOutDetails(), unitIds);
        collectOutboundUnitIds(ctx.getMaterialStockOuts(), ctx.getMaterialStockOutDetails(), unitIds);
        if (unitIds.isEmpty()) {
            ctx.setProdUnitNames(Collections.emptyMap());
            return;
        }
        ctx.setProdUnitNames(productionUnitMapper.selectBatchIds(unitIds).stream()
                .collect(Collectors.toMap(ProductionUnit::getProdUnitId,
                        unit -> unit.getProdUnitName() == null ? "" : unit.getProdUnitName(), (a, b) -> a)));
    }

    /**
     * 收集入库单及其明细的仓库ID
     *
     * @param stockIns  入库单
     * @param detailMap 入库单ID → 明细
     * @param unitIds   仓库ID集合（输出）
     */
    private void collectInboundUnitIds(List<StockIn> stockIns, Map<Long, List<StockInDetail>> detailMap,
                                       Set<Long> unitIds) {
        if (stockIns == null) {
            return;
        }
        for (StockIn stockIn : stockIns) {
            addUnitId(unitIds, stockIn.getProdUnitId());
            List<StockInDetail> details = detailMap == null ? null : detailMap.get(stockIn.getInId());
            if (details != null) {
                details.forEach(detail -> addUnitId(unitIds, detail.getProdUnitId()));
            }
        }
    }

    /**
     * 收集出库单及其明细的仓库ID
     *
     * @param stockOuts 出库单
     * @param detailMap 出库单ID → 明细
     * @param unitIds   仓库ID集合（输出）
     */
    private void collectOutboundUnitIds(List<StockOut> stockOuts, Map<Long, List<StockOutDetail>> detailMap,
                                        Set<Long> unitIds) {
        if (stockOuts == null) {
            return;
        }
        for (StockOut stockOut : stockOuts) {
            addUnitId(unitIds, stockOut.getProdUnitId());
            List<StockOutDetail> details = detailMap == null ? null : detailMap.get(stockOut.getOutId());
            if (details != null) {
                details.forEach(detail -> addUnitId(unitIds, detail.getProdUnitId()));
            }
        }
    }

    /**
     * 仓库ID非空时加入集合
     *
     * @param unitIds 仓库ID集合
     * @param unitId  仓库ID
     */
    private void addUnitId(Set<Long> unitIds, Long unitId) {
        if (unitId != null) {
            unitIds.add(unitId);
        }
    }

    /**
     * 单据状态是否为已作废
     * <p>采购单状态字段为 Object，统一转字符串比较；已作废单据不计入批次统计。</p>
     *
     * @param status 单据状态
     * @return 已作废返回 true
     */
    private boolean isVoided(Object status) {
        return "已作废".equals(status == null ? null : String.valueOf(status));
    }

    // endregion
}
