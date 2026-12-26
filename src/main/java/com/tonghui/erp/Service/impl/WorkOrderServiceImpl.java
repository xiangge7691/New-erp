package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Production.ProcessTemplateRefreshResultDto;
import com.tonghui.erp.Common.Dto.Production.ProductionDurationSummaryDto;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Common.utils.PreparationTemplateValidator;
import com.tonghui.erp.Common.utils.ProductionDurationUtils;
import com.tonghui.erp.Common.utils.WorkOrderStatusPolicy;
import com.tonghui.erp.Data.Entity.Equipment;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.Role;
import com.tonghui.erp.Data.Entity.UserRole;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import com.tonghui.erp.Service.PreparationProcessTemplateService;
import com.tonghui.erp.Service.PreparationService;
import com.tonghui.erp.Service.ProductionPlanService;
import com.tonghui.erp.Service.RoleService;
import com.tonghui.erp.Service.UserRoleService;
import com.tonghui.erp.Service.WorkOrderProcessExecutionService;
import com.tonghui.erp.Service.WorkOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 工单服务实现类
 * <p>
 * 实现WorkOrderService接口，提供工单相关的业务逻辑处理，包括工单的增删改查、
 * 工单编号自动生成、高级查询等功能的具体实现
 * </p>
 *
 */
@Service
public class WorkOrderServiceImpl extends ServiceImpl<WorkOrderMapper, WorkOrder>
        implements WorkOrderService {

    // region 日志
    // ===================================
    // 日志
    // ===================================

    private static final Logger log = LoggerFactory.getLogger(WorkOrderServiceImpl.class);

    // endregion

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /** 制剂服务，用于获取制剂信息 */
    @Autowired
    private PreparationService preparationService;

    /** 制剂工序模板服务，用于拉取工序模板 */
    @Autowired
    private PreparationProcessTemplateService preparationProcessTemplateService;

    /** 工单工序执行记录服务，用于自动绑定工序记录 */
    @Autowired
    private WorkOrderProcessExecutionService workOrderProcessExecutionService;

    /** 配置室/设备关联校验器，用于工序模板绑定兜底解析 */
    @Autowired
    private PreparationTemplateValidator preparationTemplateValidator;

    /** 生产计划服务，用于工单变更后联动刷新关联计划的状态 */
    @Autowired
    private ProductionPlanService productionPlanService;

    /** 用户角色服务，用于刷新工序模板的管理员权限校验 */
    @Autowired
    private UserRoleService userRoleService;

    /** 角色服务，用于刷新工序模板的管理员权限校验 */
    @Autowired
    private RoleService roleService;

    // endregion

    // region 分页查询方法
    // ===================================
    // 分页查询方法
    // ===================================

    /**
     * 分页查询工单列表
     *
     * @param pageRequestDto 分页请求参数，包含页码和每页数量
     * @return 工单分页结果
     */
    @Override
    public PagedResult<WorkOrder> getWorkOrderList(PageRequestDto pageRequestDto) {
        Page<WorkOrder> page = new Page<>(pageRequestDto.getPageIndex(), pageRequestDto.getPageSize());
        Page<WorkOrder> workOrderPage = this.page(page);

        // 批量填充关联生产计划编号
        fillPlanNumbers(workOrderPage.getRecords());

        PagedResult<WorkOrder> pagedResult = new PagedResult<>();
        pagedResult.setItems(workOrderPage.getRecords());
        pagedResult.setTotalCount(workOrderPage.getTotal());
        pagedResult.setPageIndex(pageRequestDto.getPageIndex());
        pagedResult.setPageSize(pageRequestDto.getPageSize());

        return pagedResult;
    }

    // endregion

    // region 基础CRUD操作
    // ===================================
    // 基础CRUD操作
    // ===================================

    /**
     * 新增工单
     * <p>
     * 自动根据preparationId填充制剂编码和名称，设置创建时间和更新时间，
     * 以及当前操作用户作为创建人和更新人
     * </p>
     *
     * @param workOrder 工单实体
     * @return 操作是否成功
     */
    /** 工单编号生成最大重试次数 */
    private static final int MAX_RETRY = 3;

    @Override
    @Transactional
    public boolean addWorkOrder(WorkOrder workOrder) {
        // 如果提供了preparationId但没有提供preparationCode和preparationName，则从Preparation表中获取
        if (workOrder.getPreparationId() != null &&
            (workOrder.getPreparationCode() == null || workOrder.getPreparationCode().isEmpty()) &&
            (workOrder.getPreparationName() == null || workOrder.getPreparationName().isEmpty())) {

            Preparation preparation = preparationService.getPreparationById(workOrder.getPreparationId());
            if (preparation != null) {
                workOrder.setPreparationCode(preparation.getPreparationCode());
                workOrder.setPreparationName(preparation.getPreparationName());
            }
        }

        // 如果preparationCode仍然为空，则抛出异常
        if (workOrder.getPreparationCode() == null || workOrder.getPreparationCode().isEmpty()) {
            throw new RuntimeException("创建失败: preparation_code不能为空，请提供制剂信息");
        }

        // 冻结价格快照：预计成本价、销售单价在工单创建时固定，避免制剂改价后历史核算漂移
        if (workOrder.getEstimatedCostPriceSnapshot() == null || workOrder.getSalesPrice() == null) {
            Preparation snapshotPreparation = resolvePreparation(workOrder);
            if (snapshotPreparation != null) {
                if (workOrder.getEstimatedCostPriceSnapshot() == null) {
                    workOrder.setEstimatedCostPriceSnapshot(snapshotPreparation.getEstimatedCostPrice());
                }
                if (workOrder.getSalesPrice() == null) {
                    workOrder.setSalesPrice(snapshotPreparation.getSalesPrice());
                }
            }
        }

        // 设置创建时间和更新时间
        LocalDateTime now = LocalDateTime.now();
        workOrder.setCreatedTime(now);
        workOrder.setUpdatedTime(now);

        // 根据日期字段自动计算工单状态
        workOrder.setCurrentStatus(resolveStatus(workOrder.getConfigDate(),
                workOrder.getConfigCompleteTime(), workOrder.getArchiveTime(),
                workOrder.getInspectionStart(), workOrder.getInspectionEnd(),
                workOrder.getAuditReleaseTime(), workOrder.getInboundTime()));

        // 重试机制：处理工单编号并发冲突
        for (int i = 0; i < MAX_RETRY; i++) {
            // 首次或重试时生成编号
            if (workOrder.getWorkOrderCode() == null || workOrder.getWorkOrderCode().isEmpty()) {
                workOrder.setWorkOrderCode(generateWorkOrderCode());
            }

            try {
                boolean saved = this.save(workOrder);

                // 工单保存成功后，自动根据制剂拉取工序模板并绑定工序执行记录
                if (saved && workOrder.getPreparationId() != null) {
                    bindProcessTemplates(workOrder);
                }

                // 工单保存成功后，联动刷新关联生产计划的状态（待生产→生产中）
                if (saved && workOrder.getPlanId() != null) {
                    productionPlanService.refreshPlanStatus(workOrder.getPlanId().intValue());
                }

                return saved;
            } catch (DuplicateKeyException e) {
                // 编号冲突，清空编号后重试
                workOrder.setWorkOrderCode(null);
                if (i == MAX_RETRY - 1) {
                    throw new RuntimeException("创建失败: 工单编号生成冲突，请稍后重试", e);
                }
            }
        }

        return false;
    }

    /**
     * 解析工单对应制剂（优先制剂编码，兜底制剂ID）
     *
     * @param workOrder 工单
     * @return 制剂；均未匹配返回 null
     */
    private Preparation resolvePreparation(WorkOrder workOrder) {
        if (StringUtils.hasText(workOrder.getPreparationCode())) {
            Preparation preparation = preparationService.getPreparationByCode(workOrder.getPreparationCode());
            if (preparation != null) {
                return preparation;
            }
        }
        if (workOrder.getPreparationId() != null) {
            return preparationService.getPreparationById(workOrder.getPreparationId());
        }
        return null;
    }

    /**
     * 更新工单
     * <p>自动更新更新时间和更新人信息，根据日期字段重新计算工单状态，更新后联动刷新关联生产计划的状态</p>
     *
     * @param workOrder 工单实体，包含要更新的字段信息
     * @return 操作是否成功
     */
    @Override
    @Transactional
    public boolean updateWorkOrder(WorkOrder workOrder) {
        // 根据日期字段自动计算工单状态（未提交的日期字段沿用数据库现有值）
        WorkOrder existing = workOrder.getWorkOrderId() != null ? this.getById(workOrder.getWorkOrderId()) : null;
        LocalDateTime configDate = workOrder.getConfigDate() != null ? workOrder.getConfigDate()
                : (existing != null ? existing.getConfigDate() : null);
        LocalDateTime configCompleteTime = workOrder.getConfigCompleteTime() != null ? workOrder.getConfigCompleteTime()
                : (existing != null ? existing.getConfigCompleteTime() : null);
        LocalDateTime archiveTime = workOrder.getArchiveTime() != null ? workOrder.getArchiveTime()
                : (existing != null ? existing.getArchiveTime() : null);
        LocalDateTime inspectionStart = workOrder.getInspectionStart() != null ? workOrder.getInspectionStart()
                : (existing != null ? existing.getInspectionStart() : null);
        LocalDateTime inspectionEnd = workOrder.getInspectionEnd() != null ? workOrder.getInspectionEnd()
                : (existing != null ? existing.getInspectionEnd() : null);
        LocalDateTime auditReleaseTime = workOrder.getAuditReleaseTime() != null ? workOrder.getAuditReleaseTime()
                : (existing != null ? existing.getAuditReleaseTime() : null);
        LocalDateTime inboundTime = workOrder.getInboundTime() != null ? workOrder.getInboundTime()
                : (existing != null ? existing.getInboundTime() : null);
        workOrder.setCurrentStatus(resolveStatus(configDate, configCompleteTime, archiveTime,
                inspectionStart, inspectionEnd, auditReleaseTime, inboundTime));

        boolean updated = this.updateById(workOrder);

        // 更新成功后，联动刷新关联生产计划的状态（如工单出库后计划变为已完成）
        if (updated && workOrder.getPlanId() != null) {
            productionPlanService.refreshPlanStatus(workOrder.getPlanId().intValue());
        }

        return updated;
    }

    /**
     * 删除工单
     * <p>删除后联动刷新关联生产计划的状态</p>
     *
     * @param workOrderId 工单ID
     * @return 操作是否成功
     */
    @Override
    @Transactional
    public boolean deleteWorkOrder(Long workOrderId) {
        // 删除前查询工单，获取关联计划ID用于状态刷新
        WorkOrder workOrder = this.getById(workOrderId);
        boolean removed = this.removeById(workOrderId);

        // 删除成功后，联动刷新关联生产计划的状态
        if (removed && workOrder != null && workOrder.getPlanId() != null) {
            productionPlanService.refreshPlanStatus(workOrder.getPlanId().intValue());
        }

        return removed;
    }

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据ID查询工单
     *
     * @param workOrderId 工单ID
     * @return 工单实体，不存在则返回null
     */
    @Override
    public WorkOrder getWorkOrderById(Long workOrderId) {
        return this.getById(workOrderId);
    }

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询工单（支持多条件组合查询和时间范围筛选）
     * <p>支持按工单ID、工单编号、工单名称、制剂、关联计划ID、关联计划名称、关联计划编号、当前状态等条件精确或模糊查询</p>
     *
     * @param workOrder 查询条件实体，非null字段将作为等值或模糊查询条件
     * @param keyword   关键字（对工单编号、工单名称、制剂编码、制剂名称、关联计划名称、关联计划编号进行模糊匹配，可选）
     * @param createdTimeStart 创建时间起始值（含）
     * @param createdTimeEnd   创建时间结束值（含）
     * @param updatedTimeStart 更新时间起始值（含）
     * @param updatedTimeEnd   更新时间结束值（含）
     * @param configDateStart  配置日期起始值（含）
     * @param configDateEnd    配置日期结束值（含）
     * @param pageNum          页码，从0开始
     * @param pageSize         每页数量
     * @return 工单分页结果
     */
    @Override
    public Page<WorkOrder> queryWorkOrders(WorkOrder workOrder,
                                           String keyword,
                                           LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                           LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                           LocalDateTime configDateStart, LocalDateTime configDateEnd,
                                           int pageNum, int pageSize) {
        int actualPageNum = pageNum + 1;

        Page<WorkOrder> page = new Page<>(actualPageNum, pageSize);
        QueryWrapper<WorkOrder> wrapper = buildQueryWrapper(workOrder, keyword,
                createdTimeStart, createdTimeEnd, updatedTimeStart, updatedTimeEnd,
                configDateStart, configDateEnd);

        Page<WorkOrder> result = this.page(page, wrapper);

        // 批量填充关联生产计划编号（planNumber 为非表字段，需手动填充）
        fillPlanNumbers(result.getRecords());
        // 回填生产用时（配置日期 → 成品入库时间，派生字段，不落库）
        fillProductionDuration(result.getRecords());

        return result;
    }

    /**
     * 汇总当前筛选条件下的平均生产时间
     * <p>
     * 统计口径与列表查询完全一致（复用同一 QueryWrapper），不受分页影响；
     * 生产任务口径：配置日期 → 成品入库时间，仅统计有效生产用时，
     * 按制剂维度拆分平均生产时间
     * </p>
     *
     * @param workOrder        查询条件实体
     * @param keyword          关键字（对工单编号、工单名称、制剂编码、制剂名称、关联计划名称、关联计划编号模糊匹配）
     * @param createdTimeStart 创建时间起始值（含）
     * @param createdTimeEnd   创建时间结束值（含）
     * @param updatedTimeStart 更新时间起始值（含）
     * @param updatedTimeEnd   更新时间结束值（含）
     * @param configDateStart  配置日期起始值（含）
     * @param configDateEnd    配置日期结束值（含）
     * @return 平均生产时间汇总
     */
    @Override
    public ProductionDurationSummaryDto getProductionDurationSummary(WorkOrder workOrder,
                                                                     String keyword,
                                                                     LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                                                     LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                                                     LocalDateTime configDateStart, LocalDateTime configDateEnd) {
        // 复用列表查询的筛选条件，仅查询统计所需字段
        QueryWrapper<WorkOrder> wrapper = buildQueryWrapper(workOrder, keyword,
                createdTimeStart, createdTimeEnd, updatedTimeStart, updatedTimeEnd,
                configDateStart, configDateEnd);
        wrapper.select("preparation_id", "preparation_code", "preparation_name",
                "config_date", "inbound_time", "current_status");

        List<WorkOrder> workOrders = this.list(wrapper);
        if (workOrders.isEmpty()) {
            return new ProductionDurationSummaryDto();
        }

        // 组装有效生产用时样本（排除作废任务）
        List<ProductionDurationUtils.DurationSample> samples = new ArrayList<>();
        for (WorkOrder item : workOrders) {
            if ("作废".equals(item.getCurrentStatus())) {
                continue;
            }
            BigDecimal durationHours = ProductionDurationUtils.calcHours(item.getConfigDate(), item.getInboundTime());
            if (durationHours != null) {
                samples.add(new ProductionDurationUtils.DurationSample(
                        item.getPreparationId(),
                        item.getPreparationCode(),
                        item.getPreparationName(),
                        durationHours));
            }
        }
        return ProductionDurationUtils.summarize(samples);
    }

    /**
     * 构建工单查询条件
     * <p>
     * 列表查询与平均生产时间统计共用，避免两处筛选条件不一致
     * </p>
     *
     * @param workOrder        查询条件实体
     * @param keyword          关键字
     * @param createdTimeStart 创建时间起始值（含）
     * @param createdTimeEnd   创建时间结束值（含）
     * @param updatedTimeStart 更新时间起始值（含）
     * @param updatedTimeEnd   更新时间结束值（含）
     * @param configDateStart  配置日期起始值（含）
     * @param configDateEnd    配置日期结束值（含）
     * @return 查询条件
     */
    private QueryWrapper<WorkOrder> buildQueryWrapper(WorkOrder workOrder,
                                                      String keyword,
                                                      LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                                      LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                                      LocalDateTime configDateStart, LocalDateTime configDateEnd) {
        QueryWrapper<WorkOrder> wrapper = new QueryWrapper<>();

        if (StringUtils.hasText(keyword)) {
            // 关键字对工单编号、工单名称、制剂编码、制剂名称、关联计划名称、关联计划编号进行模糊匹配
            List<Long> planIdsByNumber = findPlanIdsByNumber(keyword);
            wrapper.and(w -> {
                w.like("work_order_code", keyword).or().like("work_order_name", keyword)
                        .or().like("preparation_code", keyword).or().like("preparation_name", keyword)
                        .or().like("plan_name", keyword);
                // 关联计划编号不在工单表，需先在生产计划表中模糊匹配出计划ID，再按 plan_id 过滤
                if (!planIdsByNumber.isEmpty()) {
                    w.or().in("plan_id", planIdsByNumber);
                }
            });
        }
        if (workOrder.getWorkOrderId() != null) {
            wrapper.eq("work_order_id", workOrder.getWorkOrderId());
        }
        if (StringUtils.hasText(workOrder.getWorkOrderCode())) {
            wrapper.like("work_order_code", workOrder.getWorkOrderCode());
        }
        if (StringUtils.hasText(workOrder.getWorkOrderName())) {
            wrapper.like("work_order_name", workOrder.getWorkOrderName());
        }
        if (workOrder.getPreparationId() != null) {
            wrapper.eq("preparation_id", workOrder.getPreparationId());
        }
        if (workOrder.getPlanId() != null) {
            wrapper.eq("plan_id", workOrder.getPlanId());
        }
        if (StringUtils.hasText(workOrder.getPlanName())) {
            wrapper.like("plan_name", workOrder.getPlanName());
        }
        // 按关联生产计划编号筛选：工单表无编号字段，先在生产计划表模糊匹配出计划ID，再按 plan_id 过滤
        if (StringUtils.hasText(workOrder.getPlanNumber())) {
            List<Long> planIdsByNumber = findPlanIdsByNumber(workOrder.getPlanNumber());
            if (planIdsByNumber.isEmpty()) {
                // 无匹配的计划编号，返回空结果
                wrapper.eq("plan_id", -1L);
            } else {
                wrapper.in("plan_id", planIdsByNumber);
            }
        }
        if (StringUtils.hasText(workOrder.getCurrentStatus())) {
            wrapper.eq("current_status", workOrder.getCurrentStatus());
        }
        if (StringUtils.hasText(workOrder.getPreparationCode())) {
            wrapper.like("preparation_code", workOrder.getPreparationCode());
        }
        if (StringUtils.hasText(workOrder.getPreparationName())) {
            wrapper.like("preparation_name", workOrder.getPreparationName());
        }
        if (workOrder.getBatchQty() != null) {
            wrapper.eq("batch_qty", workOrder.getBatchQty());
        }
        if (StringUtils.hasText(workOrder.getProducer())) {
            wrapper.like("producer", workOrder.getProducer());
        }
        if (StringUtils.hasText(workOrder.getReceiver())) {
            wrapper.like("receiver", workOrder.getReceiver());
        }
        if (workOrder.getDeliveryTime() != null) {
            wrapper.eq("delivery_time", workOrder.getDeliveryTime());
        }
        if (workOrder.getInvoicePrice() != null) {
            wrapper.eq("invoice_price", workOrder.getInvoicePrice());
        }
        if (workOrder.getInsurancePrice() != null) {
            wrapper.eq("insurance_price", workOrder.getInsurancePrice());
        }
        if (workOrder.getSettlementPrice() != null) {
            wrapper.eq("settlement_price", workOrder.getSettlementPrice());
        }
        if (StringUtils.hasText(workOrder.getBatchNumber())) {
            wrapper.like("batch_number", workOrder.getBatchNumber());
        }
        if (workOrder.getOutboundQty() != null) {
            wrapper.eq("outbound_qty", workOrder.getOutboundQty());
        }
        if (workOrder.getReceiptAmount() != null) {
            wrapper.eq("receipt_amount", workOrder.getReceiptAmount());
        }
        if (workOrder.getActualReceiptAmount() != null) {
            wrapper.eq("actual_receipt_amount", workOrder.getActualReceiptAmount());
        }
        if (workOrder.getInvoiceAmount() != null) {
            wrapper.eq("invoice_amount", workOrder.getInvoiceAmount());
        }
        if (workOrder.getSettlementAmount() != null) {
            wrapper.eq("settlement_amount", workOrder.getSettlementAmount());
        }
        if (workOrder.getReturnAmount() != null) {
            wrapper.eq("return_amount", workOrder.getReturnAmount());
        }
        if (workOrder.getCreatedBy() != null) {
            wrapper.eq("created_by", workOrder.getCreatedBy());
        }
        if (workOrder.getUpdatedBy() != null) {
            wrapper.eq("updated_by", workOrder.getUpdatedBy());
        }

        // 时间范围查询
        if (createdTimeStart != null) {
            wrapper.ge("created_time", createdTimeStart);
        }
        if (createdTimeEnd != null) {
            wrapper.le("created_time", createdTimeEnd);
        }
        if (updatedTimeStart != null) {
            wrapper.ge("updated_time", updatedTimeStart);
        }
        if (updatedTimeEnd != null) {
            wrapper.le("updated_time", updatedTimeEnd);
        }
        // 配置日期时间范围查询
        if (configDateStart != null) {
            wrapper.ge("config_date", configDateStart);
        }
        if (configDateEnd != null) {
            wrapper.le("config_date", configDateEnd);
        }

        // 按创建时间倒序排列，新创建的显示在最前
        wrapper.orderByDesc("created_time");
        return wrapper;
    }

    /**
     * 回填工单生产用时
     * <p>
     * 生产用时 = 配置日期 → 成品入库时间，任一为空或时间倒挂时保持为空
     * </p>
     *
     * @param workOrders 工单列表
     */
    private void fillProductionDuration(List<WorkOrder> workOrders) {
        if (workOrders == null || workOrders.isEmpty()) {
            return;
        }
        for (WorkOrder workOrder : workOrders) {
            workOrder.setProductionDurationHours(
                    ProductionDurationUtils.calcHours(workOrder.getConfigDate(), workOrder.getInboundTime()));
        }
    }

    /**
     * 根据关键字在生产计划表的生产计划编号（plan_number）中模糊匹配，返回匹配的计划ID列表
     * <p>
     * 工单表未冗余生产计划编号字段，需通过 plan_id 关联 production_plan 表查询
     * </p>
     *
     * @param keyword 关联计划编号关键字（可为空）
     * @return 匹配的生产计划ID列表（无匹配返回空列表）
     */
    private List<Long> findPlanIdsByNumber(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return new ArrayList<>();
        }
        List<ProductionPlan> plans = productionPlanService.list(
                new QueryWrapper<ProductionPlan>().like("plan_number", keyword));
        return plans.stream().map(Plan -> Plan.getId().longValue()).collect(Collectors.toList());
    }

    /**
     * 批量填充工单列表中关联生产计划的编号
     * <p>
     * 收集所有非空的 planId，一次性查询对应的 ProductionPlan，
     * 再将 planNumber 回填到各工单实体的 planNumber 字段
     * </p>
     *
     * @param workOrders 工单列表
     */
    private void fillPlanNumbers(List<WorkOrder> workOrders) {
        if (workOrders == null || workOrders.isEmpty()) {
            return;
        }

        // 收集所有非空的 planId（去重）
        List<Long> planIds = workOrders.stream()
                .map(WorkOrder::getPlanId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());

        if (planIds.isEmpty()) {
            return;
        }

        // 批量查询关联的生产计划
        List<ProductionPlan> plans = productionPlanService.listByIds(planIds);
        if (plans.isEmpty()) {
            return;
        }

        // 构建 planId -> planNumber 的映射
        java.util.Map<Long, String> planNumberMap = plans.stream()
                .collect(Collectors.toMap(
                        p -> p.getId().longValue(),
                        ProductionPlan::getPlanNumber,
                        (a, b) -> a));

        // 回填 planNumber
        for (WorkOrder workOrder : workOrders) {
            if (workOrder.getPlanId() != null) {
                workOrder.setPlanNumber(planNumberMap.get(workOrder.getPlanId()));
            }
        }
    }

    // endregion

    // region 状态管理
    // ===================================
    // 状态管理
    // ===================================

    /**
     * 根据日期字段计算工单当前状态
     * <p>
     * 状态流转规则（依据配置日期、配置完成日期、检验、放行、入库、归档时间）：
     * <ul>
     *   <li>待生产 - 配置日期为空</li>
     *   <li>生产中 - 配置日期有值 且 配置完成日期为空</li>
     *   <li>已生产 - 配置完成日期有值</li>
     *   <li>检验中 - 检验开始时间有值</li>
     *   <li>已检验 - 检验完成时间有值</li>
     *   <li>已放行 - 审核放行时间有值，且无入库时间或入库时间早于放行时间</li>
     *   <li>已入库 - 入库时间有值，且不早于审核放行时间（放行后自动入库）</li>
     *   <li>已归档 - 归档时间有值</li>
     * </ul>
     * 在工单新增、更新时调用，保证 current_status 列与日期字段实时一致。
     * 判定规则统一由 {@link WorkOrderStatusPolicy#resolve} 承载。
     * </p>
     *
     * @param configDate         配置日期
     * @param configCompleteTime 配置完成日期
     * @param archiveTime        归档时间
     * @param inspectionStart    检验开始时间
     * @param inspectionEnd      检验完成时间
     * @param auditReleaseTime   审核放行时间
     * @param inboundTime        入库时间
     * @return 计算后的工单状态
     */
    private String resolveStatus(LocalDateTime configDate, LocalDateTime configCompleteTime,
            LocalDateTime archiveTime, LocalDateTime inspectionStart, LocalDateTime inspectionEnd,
            LocalDateTime auditReleaseTime, LocalDateTime inboundTime) {
        return WorkOrderStatusPolicy.resolve(configDate, configCompleteTime, archiveTime,
                inspectionStart, inspectionEnd, auditReleaseTime, inboundTime);
    }

    // endregion

    // region 工序模板绑定
    // ===================================
    // 工序模板绑定
    // ===================================

    /**
     * 根据制剂ID拉取工序模板，转换为工单工序执行记录并批量保存
     * <p>
     * 在新增工单时自动调用，将制剂的工序模板绑定到工单的工序执行记录中。
     * 配置室/设备一律按模板中的 ID 写入，确保同房同名设备也能精确绑定；
     * 仅当历史模板 ID 为空时才按名称唯一兜底，无法唯一确定则跳过并记录日志。
     * </p>
     *
     * @param workOrder 工单实体（需已保存，包含workOrderId）
     */
    private void bindProcessTemplates(WorkOrder workOrder) {
        List<PreparationProcessTemplate> templates =
                preparationProcessTemplateService.findByPreparationId(workOrder.getPreparationId());

        if (templates == null || templates.isEmpty()) {
            return;
        }

        List<WorkOrderProcessExecution> executions = new ArrayList<>();
        for (PreparationProcessTemplate template : templates) {
            WorkOrderProcessExecution exec = new WorkOrderProcessExecution();
            exec.setWorkOrderId(workOrder.getWorkOrderId());
            exec.setProcessTypeId(template.getProcessTypeId());
            exec.setStepOrder(template.getStepOrder());
            exec.setProcessQty(template.getStandardQty());
            exec.setUnitId(template.getUnitId());
            exec.setKeyProcessParams(template.getKeyProcessParams());
            exec.setRemark(template.getRemark());

            // 配置室/设备按模板ID精确绑定；仅历史模板ID为空时按名称唯一兜底
            Integer roomId = template.getRoomId();
            Equipment equipment = preparationTemplateValidator.resolveEquipmentForBinding(
                    template.getEquipmentId(), template.getEquipmentDesc(), roomId);
            if (equipment != null) {
                Integer equipmentRoomId = equipment.getRoomId();
                if (roomId == null) {
                    roomId = equipmentRoomId;
                } else if (equipmentRoomId != null && !roomId.equals(equipmentRoomId)) {
                    // 设备当前所在房间为权威值，避免模板房间过期导致记录不一致
                    log.warn("工序模板[{}]房间与设备不一致，按设备所在房间绑定：templateRoomId={}, equipmentRoomId={}",
                            template.getTemplateId(), roomId, equipmentRoomId);
                    roomId = equipmentRoomId;
                }
                exec.setEquipmentId(equipment.getEquipmentId());
            }
            if (roomId != null) {
                exec.setRoomId(roomId);
            }

            exec.setStatus("待执行");
            exec.setIsDeleted(0);
            exec.setVersion(1);
            executions.add(exec);
        }

        workOrderProcessExecutionService.batchSave(workOrder.getWorkOrderId(), executions);
    }

    // endregion

    // region 工单编号生成
    // ===================================
    // 工单编号生成
    // ===================================

    /**
     * 自动生成工单编号
     * <p>
     * 编号格式：GD + 年月日(8位) + 序号(4位)，例如：GD202512010001
     * 序号根据当天已有的最大编号自动递增
     * </p>
     *
     * @return 生成的唯一工单编号
     */
    @Override
    public String generateWorkOrderCode() {
        // 生成工单编号格式: GD + 年月日 + 4位序号，例如: GD202512010001
        LocalDate today = LocalDate.now();
        String dateStr = today.format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String prefix = "GD" + dateStr;
        
        // 查询当天最大的工单编号（绕过软删除，避免删除后编号重复）
        String lastCode = baseMapper.selectMaxCodeByPrefix(prefix);
        
        int nextSeq = 1;
        if (lastCode != null) {
            try {
                String seqPart = lastCode.substring(prefix.length());
                nextSeq = Integer.parseInt(seqPart) + 1;
            } catch (Exception e) {
                // 解析失败，使用默认序号1
                nextSeq = 1;
            }
        }
        
        return String.format("%s%04d", prefix, nextSeq);
    }

    /**
     * 查询生产中任务列表（供请检记录下拉选择）
     * <p>
     * 筛选状态为"生产中"的工单（configDate有值且configCompleteTime为空），
     * 支持按关键字模糊匹配工单编号/制剂编码/制剂名称
     * </p>
     *
     * @param keyword   关键字（可选）
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页大小
     * @return 生产中任务分页结果
     */
    @Override
    public Page<WorkOrder> getInProgressWorkOrders(String keyword, int pageIndex, int pageSize) {
        int actualPageNum = pageIndex + 1;
        Page<WorkOrder> page = new Page<>(actualPageNum, pageSize);
        QueryWrapper<WorkOrder> wrapper = new QueryWrapper<>();

        // 筛选"生产中"状态：configDate有值 且 configCompleteTime为空
        wrapper.isNotNull("config_date");
        wrapper.isNull("config_complete_time");
        wrapper.eq("is_deleted", 0);

        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w
                    .like("work_order_code", keyword)
                    .or().like("preparation_code", keyword)
                    .or().like("preparation_name", keyword));
        }

        wrapper.orderByDesc("created_time");
        return this.page(page, wrapper);
    }

    /**
     * 按出库类型筛选工单列表（供出库单关联生产任务下拉选择）
     * <p>
     * 销售出库：仅展示"已生产"及之后状态的工单（configCompleteTime有值），
     * 因为销售出库的成品必须已经生产完成。
     * 生产领料出库：仅展示"已生产"之前状态的工单（configCompleteTime为空），
     * 因为领料出库发生在生产过程中。
     * </p>
     *
     * @param outType   出库类型（销售出库/生产领料出库）
     * @param keyword   关键字（可选，模糊匹配工单编号/制剂编码/制剂名称）
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页大小
     * @return 符合条件的工单分页结果
     */
    @Override
    public Page<WorkOrder> getWorkOrdersByOutType(String outType, String keyword, int pageIndex, int pageSize) {
        int actualPageNum = pageIndex + 1;
        Page<WorkOrder> page = new Page<>(actualPageNum, pageSize);
        QueryWrapper<WorkOrder> wrapper = new QueryWrapper<>();
        wrapper.eq("is_deleted", 0);

        if ("销售出库".equals(outType)) {
            // 销售出库：已生产及之后的状态（configCompleteTime不为空）
            wrapper.isNotNull("config_complete_time");
        } else if ("生产领料出库".equals(outType)) {
            // 生产领料出库：已生产之前的状态（待生产、生产中，configCompleteTime为空）
            wrapper.isNull("config_complete_time");
        }

        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w
                    .like("work_order_code", keyword)
                    .or().like("preparation_code", keyword)
                    .or().like("preparation_name", keyword));
        }

        wrapper.orderByDesc("created_time");
        return this.page(page, wrapper);
    }

    /**
     * 同步工单时间字段并重新计算状态
     * <p>
     * 当请检记录、检验记录、审核放行绑定了生产任务时，
     * 自动将对应时间回填到工单并触发状态流转。
     * 仅在对应时间字段当前为空时才更新，避免覆盖已有数据。
     * </p>
     *
     * @param workOrderId 工单ID
     * @param timeField   要更新的时间字段名（inspectionStart/inspectionEnd/auditReleaseTime/inboundTime）
     * @param timeValue   时间值
     * @return 是否更新成功
     */
    @Override
    @Transactional
    public boolean syncWorkOrderTime(Long workOrderId, String timeField, LocalDateTime timeValue) {
        if (workOrderId == null || timeValue == null || !StringUtils.hasText(timeField)) {
            return false;
        }

        WorkOrder existing = this.getById(workOrderId);
        if (existing == null) {
            return false;
        }

        // 根据字段名设置对应的时间字段，仅在当前值为空时更新
        switch (timeField) {
            case "inspectionStart":
                if (existing.getInspectionStart() != null) {
                    return false; // 已有值，不覆盖
                }
                existing.setInspectionStart(timeValue);
                break;
            case "inspectionEnd":
                if (existing.getInspectionEnd() != null) {
                    return false; // 已有值，不覆盖
                }
                existing.setInspectionEnd(timeValue);
                break;
            case "auditReleaseTime":
                if (existing.getAuditReleaseTime() != null) {
                    return false; // 已有值，不覆盖
                }
                existing.setAuditReleaseTime(timeValue);
                break;
            case "inboundTime":
                if (existing.getInboundTime() != null) {
                    return false; // 已有值，不覆盖
                }
                existing.setInboundTime(timeValue);
                break;
            default:
                return false; // 不支持的字段
        }

        // 重新计算工单状态
        LocalDateTime configDate = existing.getConfigDate();
        LocalDateTime configCompleteTime = existing.getConfigCompleteTime();
        LocalDateTime archiveTime = existing.getArchiveTime();
        LocalDateTime inspectionStart = existing.getInspectionStart();
        LocalDateTime inspectionEnd = existing.getInspectionEnd();
        LocalDateTime auditReleaseTime = existing.getAuditReleaseTime();
        LocalDateTime inboundTime = existing.getInboundTime();
        existing.setCurrentStatus(resolveStatus(configDate, configCompleteTime, archiveTime,
                inspectionStart, inspectionEnd, auditReleaseTime, inboundTime));
        existing.setUpdatedTime(LocalDateTime.now());

        boolean updated = this.updateById(existing);

        // 更新成功后，联动刷新关联生产计划的状态
        if (updated && existing.getPlanId() != null) {
            productionPlanService.refreshPlanStatus(existing.getPlanId().intValue());
        }

        return updated;
    }

    /**
     * 作废工单
     * <p>
     * 将工单状态设置为"作废"，作废后不可再进行其他操作
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 是否作废成功
     */
    @Override
    public boolean voidWorkOrder(Long workOrderId) {
        WorkOrder workOrder = this.getById(workOrderId);
        if (workOrder == null) {
            return false;
        }
        // 已归档或已作废的工单不能再次作废
        if ("已归档".equals(workOrder.getCurrentStatus()) || "作废".equals(workOrder.getCurrentStatus())) {
            return false;
        }
        UpdateWrapper<WorkOrder> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("work_order_id", workOrderId);
        updateWrapper.set("current_status", "作废");
        return this.update(updateWrapper);
    }

    /**
     * 归档工单
     * <p>
     * 将已入库（或已审核放行）的工单进行归档，设置归档时间为当前时间，
     * 工单状态自动流转为"已归档"，归档后不可再进行其他操作。
     * 仅"已入库"/"已放行"状态的工单可以归档。
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 是否归档成功
     */
    @Override
    @Transactional
    public boolean archiveWorkOrder(Long workOrderId) {
        WorkOrder workOrder = this.getById(workOrderId);
        if (workOrder == null) {
            return false;
        }
        // 已归档或已作废的工单不能再次归档
        if ("已归档".equals(workOrder.getCurrentStatus()) || "作废".equals(workOrder.getCurrentStatus())) {
            return false;
        }
        // 仅"已入库"/"已放行"状态的工单可以归档
        if (!"已入库".equals(workOrder.getCurrentStatus())
                && !WorkOrderStatusPolicy.RELEASED.equals(workOrder.getCurrentStatus())) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        workOrder.setArchiveTime(now);
        workOrder.setUpdatedTime(now);

        // 重新计算工单状态
        workOrder.setCurrentStatus(resolveStatus(
                workOrder.getConfigDate(), workOrder.getConfigCompleteTime(), workOrder.getArchiveTime(),
                workOrder.getInspectionStart(), workOrder.getInspectionEnd(),
                workOrder.getAuditReleaseTime(), workOrder.getInboundTime()));

        boolean updated = this.updateById(workOrder);

        // 更新成功后，联动刷新关联生产计划的状态
        if (updated && workOrder.getPlanId() != null) {
            productionPlanService.refreshPlanStatus(workOrder.getPlanId().intValue());
        }

        return updated;
    }

    // endregion

    // region 刷新工序模板
    // ===================================
    // 刷新工序模板
    // ===================================

    /**
     * 按制剂最新工序模板刷新工单工序（仅管理员）
     * <p>
     * 权限：当前登录用户须拥有管理员角色（启用角色名为 root 或包含"管理员"）。
     * 状态：已作废、已归档工单不可刷新；其余状态允许刷新并继承已填数据。
     * 具体同步规则见 {@link WorkOrderProcessExecutionService#refreshFromTemplate}。
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 刷新结果摘要
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProcessTemplateRefreshResultDto refreshProcessTemplate(Long workOrderId) {
        // 1. 管理员权限校验
        assertAdminRole();
        // 2. 工单校验
        if (workOrderId == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        WorkOrder order = this.getById(workOrderId);
        if (order == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        String status = order.getCurrentStatus();
        if (WorkOrderStatusPolicy.ARCHIVED.equals(status) || WorkOrderStatusPolicy.VOIDED.equals(status)
                || "已作废".equals(status)) {
            throw new IllegalArgumentException("工单已" + status + "，不能刷新工序模板");
        }
        // 3. 委托工序执行服务按最新模板同步（继承已填数据）
        return workOrderProcessExecutionService.refreshFromTemplate(order);
    }

    /**
     * 校验当前登录用户是否为管理员
     * <p>管理员口径：启用状态的角色名等于 root（忽略大小写）或包含"管理员"
     * （如 系统管理员、超级管理员）</p>
     *
     * @throws IllegalArgumentException 非管理员时抛出
     */
    private void assertAdminRole() {
        Long userId = EntityUtils.getCurrentUserId();
        if (userId == null) {
            throw new IllegalArgumentException("仅管理员可执行此操作");
        }
        List<UserRole> userRoles = userRoleService.list(
                new QueryWrapper<UserRole>().eq("user_id", userId));
        List<Long> roleIds = userRoles.stream()
                .map(UserRole::getRoleId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (roleIds.isEmpty()) {
            throw new IllegalArgumentException("仅管理员可执行此操作");
        }
        List<Role> roles = roleService.list(new QueryWrapper<Role>()
                .in("role_id", roleIds)
                .eq("role_status", 1));
        boolean admin = roles.stream()
                .map(Role::getRoleName)
                .filter(Objects::nonNull)
                .map(String::trim)
                .anyMatch(name -> "root".equalsIgnoreCase(name) || name.contains("管理员"));
        if (!admin) {
            throw new IllegalArgumentException("仅管理员可刷新工序模板");
        }
    }

    // endregion
}
