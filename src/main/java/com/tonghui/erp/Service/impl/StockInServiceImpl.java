package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Stock.StockInWithDetailsDto;
import com.tonghui.erp.Common.utils.FinishedGoodsUnitResolver;
import com.tonghui.erp.Common.utils.StockInDetailMergeUtils;
import com.tonghui.erp.Data.Entity.AcceptanceOrder;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.StockInDetail;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.AcceptanceOrderMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.ProductionPlanMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.StockInDetailMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import com.tonghui.erp.Service.StockInService;
import com.tonghui.erp.Service.StockService;
import com.tonghui.erp.Service.SystemConfigService;
import com.tonghui.erp.Service.WorkOrderService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 入库单业务实现类
 * <p>
 * 实现StockInService接口，提供入库单相关的业务逻辑处理，包括入库单及明细的增删改查、
 * 部分更新、单号自动生成、高级查询、带子表关联查询等功能的具体实现
 * </p>
 *
 */
@Service
public class StockInServiceImpl extends ServiceImpl<StockInMapper, StockIn> implements StockInService {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /** 入库单数据访问层 */
    private final StockInMapper stockInMapper;

    /** 入库单明细数据访问层 */
    private final StockInDetailMapper stockInDetailMapper;

    /** 序列号生成服务，用于自动生成入库单号 */
    private final SequenceServiceImpl sequenceService;

    /** 库存服务，用于入库确认时的库存联动 */
    private final StockService stockService;

    /** 用户数据访问层，解析操作人/更新人姓名 */
    private final UserMapper userMapper;

    /** 生产单位数据访问层，解析仓库名称 */
    private final ProductionUnitMapper productionUnitMapper;

    /** 验收单数据访问层，解析关联制剂名称 */
    private final AcceptanceOrderMapper acceptanceOrderMapper;

    /** 工单服务，用于成品入库回填工单入库时间与状态 */
    private final WorkOrderService workOrderService;

    /** 工单数据访问层，成品入库草稿按工单预填 */
    private final WorkOrderMapper workOrderMapper;

    /** 生产计划数据访问层，成品入库草稿补充计划号/计划标题 */
    private final ProductionPlanMapper productionPlanMapper;

    /** 制剂数据访问层，成品入库草稿补充制剂信息 */
    private final PreparationMapper preparationMapper;

    /** 成品计量单位解析工具，取包装工序配置的计量单位 */
    private final FinishedGoodsUnitResolver finishedGoodsUnitResolver;

    /** 系统配置服务，读取"必须PDA扫码入库"开关（使用字段注入，保持构造函数签名兼容既有测试） */
    @Autowired
    private SystemConfigService systemConfigService;

    /**
     * 构造函数注入依赖
     *
     * @param stockInMapper       入库单数据访问层
     * @param stockInDetailMapper 入库单明细数据访问层
     * @param sequenceService     序列号生成服务
     * @param stockService        库存服务
     * @param userMapper          用户数据访问层
     * @param productionUnitMapper 生产单位数据访问层
     * @param acceptanceOrderMapper 验收单数据访问层
     * @param workOrderService    工单服务
     * @param workOrderMapper     工单数据访问层
     * @param productionPlanMapper 生产计划数据访问层
     * @param preparationMapper   制剂数据访问层
     * @param finishedGoodsUnitResolver 成品计量单位解析工具
     */
    @Autowired
    public StockInServiceImpl(StockInMapper stockInMapper,
                              StockInDetailMapper stockInDetailMapper,
                              SequenceServiceImpl sequenceService,
                              StockService stockService,
                              UserMapper userMapper,
                              ProductionUnitMapper productionUnitMapper,
                              AcceptanceOrderMapper acceptanceOrderMapper,
                              WorkOrderService workOrderService,
                              WorkOrderMapper workOrderMapper,
                              ProductionPlanMapper productionPlanMapper,
                              PreparationMapper preparationMapper,
                              FinishedGoodsUnitResolver finishedGoodsUnitResolver) {
        this.stockInMapper = stockInMapper;
        this.stockInDetailMapper = stockInDetailMapper;
        this.sequenceService = sequenceService;
        this.stockService = stockService;
        this.userMapper = userMapper;
        this.productionUnitMapper = productionUnitMapper;
        this.acceptanceOrderMapper = acceptanceOrderMapper;
        this.workOrderService = workOrderService;
        this.workOrderMapper = workOrderMapper;
        this.productionPlanMapper = productionPlanMapper;
        this.preparationMapper = preparationMapper;
        this.finishedGoodsUnitResolver = finishedGoodsUnitResolver;
    }

    // endregion

    // region 基础CRUD操作
    // ===================================
    // 基础CRUD操作
    // ===================================

    /**
     * 新增入库单（含明细）并直接生效入库
     * <p>
     * 自动生成入库单号（如果未提供），保存主表和明细数据后立即联动库存表（按物品+仓库+批号 upsert）并写入库存流水。
     * 保存明细前会先按“同物料+同批号+同仓库+同库存状态+同生产日期+同有效期+同货位”合并重复行，
     * 保证入库明细、库存流水与库存批次行数一致。任一步失败抛出异常，整个事务回滚，保证原子性
     * </p>
     *
     * @param stockIn 入库单主表实体
     * @param details 入库单明细列表，不可为空
     */
    @Override
    @Transactional
    public void addStockIn(StockIn stockIn, List<StockInDetail> details) {
        // 开启"必须PDA扫码入库"时，禁止网页端直接入库（PDA 扫码确认走 confirmStockIn，不经过本入口）
        if (systemConfigService != null && systemConfigService.isPdaScanRequiredInbound()) {
            throw new RuntimeException("当前已开启必须PDA扫码入库，请在PDA端打印标签、逐条扫码并签名确认入库");
        }
        doAddStockIn(stockIn, details);
    }

    /**
     * 直接入库核心逻辑（保存主表/明细并立即联动库存）
     * <p>不校验"必须PDA扫码入库"开关：调用方分为外部直接入库与系统自动成品入库，
     * 其中审核放行自动成品入库按约定不受开关限制，因此由内部直接调用</p>
     *
     * @param stockIn 入库单主表实体
     * @param details 入库单明细列表，不可为空
     */
    private void doAddStockIn(StockIn stockIn, List<StockInDetail> details) {
        // 校验明细不能为空（添加即入库，无明细无法联动库存）
        if (details == null || details.isEmpty()) {
            throw new RuntimeException("入库单没有明细，无法入库");
        }

        // 成品入库时，关联生产任务号为必填项
        if ("成品入库".equals(stockIn.getInType())) {
            if (stockIn.getWorkOrderId() == null || !StringUtils.hasText(stockIn.getWorkOrderCode())) {
                throw new RuntimeException("成品入库时关联生产任务号为必填项");
            }
            // 成品入库时，明细分类强制设为"成品"
            for (StockInDetail detail : details) {
                detail.setCategoryName("成品");
            }
        }

        // 自动生成入库单号（如果未提供）
        if (!StringUtils.hasText(stockIn.getInCode())) {
            stockIn.setInCode(sequenceService.generateStockInCode());
        }
        // 添加即生效：直接置为已入库状态，无需草稿确认流程
        stockIn.setInStatus("已入库");

        // 保存入库单主表（入库日期未传时默认为当前时间，精确到时分秒）
        if (stockIn.getInDate() == null) {
            stockIn.setInDate(java.time.LocalDateTime.now());
        }
        stockInMapper.insert(stockIn);

        // 保存明细表（生产日期取入库日期当天）
        // 先统一补齐生产日期/有效期，再合并重复行，避免同物料同批号的明细因默认值不一致而漏合并
        java.time.LocalDate defaultDate = stockIn.getInDate().toLocalDate();
        for (StockInDetail detail : details) {
            detail.setInId(stockIn.getInId());
            // 明细未指定仓库时回填单据级仓库，保证合并键与实际入库仓库一致
            if (detail.getProdUnitId() == null) {
                detail.setProdUnitId(stockIn.getProdUnitId());
            }
            fillDefaultDates(detail, defaultDate);
        }
        // 同入库单内同物料同批号（仓库/状态/日期/货位一致）合并为一条明细
        details = StockInDetailMergeUtils.merge(details);
        for (StockInDetail detail : details) {
            stockInDetailMapper.insert(detail);
        }

        // 库存联动：按明细 upsert 库存批次并写流水（库存校验失败抛异常整体回滚）
        stockService.applyInbound(stockIn, details);

        // 成品入库时回填工单入库时间与状态（已入库）
        if ("成品入库".equals(stockIn.getInType()) && stockIn.getWorkOrderId() != null && stockIn.getInDate() != null) {
            workOrderService.syncWorkOrderTime(stockIn.getWorkOrderId(), "inboundTime", stockIn.getInDate());
        }
    }

    /**
     * 按工单直接创建成品入库单
     * <p>
     * 审核放行完成后调用：从工单及其生产计划、制剂主数据预填成品入库信息，
     * 自动选择启用的成品仓库并直接生成“已入库”状态的入库单，同步库存批次与工单入库时间。
     * 同一工单已存在有效成品入库单（非草稿、非已取消）时不再重复创建，仅补齐工单入库时间；
     * 已取消的入库单不占用额度，放行时会重新生成
     * </p>
     *
     * @param workOrderId 工单ID
     * @param inDate      入库时间，为空时取当前时间
     * @return 创建后的入库单；工单不存在或已存在有效成品入库单时返回 null
     */
    @Override
    @Transactional
    public StockIn createFinishedStockInbound(Long workOrderId, LocalDateTime inDate) {
        if (workOrderId == null) {
            return null;
        }
        WorkOrder workOrder = workOrderMapper.selectById(workOrderId);
        if (workOrder == null) {
            return null;
        }
        // 同一工单只生成一张有效成品入库单：草稿/已取消不占用额度，重复触发（如多入口放行）时不再创建
        List<StockIn> existingStockIns = list(new QueryWrapper<StockIn>()
                .eq("work_order_id", workOrderId)
                .eq("in_type", "成品入库")
                .orderByAsc("in_id"));
        List<StockIn> effectiveStockIns = existingStockIns.stream()
                .filter(s -> s.getInStatus() == null
                        || (!"草稿".equals(s.getInStatus()) && !"已取消".equals(s.getInStatus())))
                .collect(Collectors.toList());
        if (!effectiveStockIns.isEmpty()) {
            // 已有有效入库单时补齐工单入库时间，避免工单状态停留在“已放行”
            StockIn first = effectiveStockIns.get(0);
            if (first.getInDate() != null) {
                workOrderService.syncWorkOrderTime(workOrderId, "inboundTime", first.getInDate());
            }
            return null;
        }
        // 自动选择启用的成品仓库（排除半成品库）
        ProductionUnit warehouse = productionUnitMapper.selectOne(new QueryWrapper<ProductionUnit>()
                .eq("is_deleted", 0)
                .eq("prod_unit_status", 1)
                .like("prod_unit_name", "成品")
                .notLike("prod_unit_name", "半成品")
                .orderByAsc("prod_unit_id")
                .last("LIMIT 1"));
        if (warehouse == null) {
            throw new IllegalArgumentException("未配置启用的成品仓库，无法自动创建成品入库单");
        }
        ProductionPlan plan = workOrder.getPlanId() == null ? null
                : productionPlanMapper.selectById(workOrder.getPlanId());
        Preparation preparation = workOrder.getPreparationId() == null ? null
                : preparationMapper.selectById(workOrder.getPreparationId());
        BigDecimal quantity = workOrder.getFinishedQty() != null
                ? workOrder.getFinishedQty() : workOrder.getBatchQty();
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("工单未录入成品数量，无法自动创建成品入库单");
        }

        StockIn stockIn = new StockIn();
        stockIn.setInType("成品入库");
        stockIn.setProdUnitId(warehouse.getProdUnitId());
        stockIn.setWorkOrderId(workOrder.getWorkOrderId());
        stockIn.setWorkOrderCode(workOrder.getWorkOrderCode());
        // 关联单号取工单号，便于审批工作台与上下游单据按生产任务关联检索
        stockIn.setRelatedOrder(workOrder.getWorkOrderCode());
        stockIn.setPlanNumber(plan != null ? plan.getPlanNumber() : workOrder.getPlanNumber());
        stockIn.setPlanTitle(plan != null ? plan.getPlanName() : workOrder.getPlanName());
        stockIn.setInDate(inDate == null ? LocalDateTime.now().withNano(0) : inDate);
        stockIn.setRemark("审核放行通过自动生成成品入库单");

        StockInDetail detail = new StockInDetail();
        detail.setProdUnitId(warehouse.getProdUnitId());
        detail.setItemType("preparation");
        detail.setItemId(workOrder.getPreparationId() != null ? workOrder.getPreparationId()
                : preparation == null ? null : preparation.getPreparationId());
        detail.setItemCode(workOrder.getPreparationCode());
        detail.setItemName(workOrder.getPreparationName());
        detail.setCategoryName("成品");
        // 成品计量单位取工序模板「包装」工序配置的单位；
        // preparation.unit_name / production_plan.unit_name 存的是委托单位（医院名称），不能作为计量单位
        detail.setUnitName(finishedGoodsUnitResolver.resolve(
                workOrder.getPreparationId() != null ? workOrder.getPreparationId()
                        : preparation == null ? null : preparation.getPreparationId()));
        detail.setBatchNumber(workOrder.getBatchNumber());
        detail.setProductionDate(resolveProductionDate(workOrder, plan));
        detail.setQuantity(quantity);
        // 放行通过即质量合格
        detail.setStockStatus("合格");

        // 直接入库：生成已入库单、联动库存批次与流水，并回填工单入库时间
        // 审核放行自动成品入库按约定不走PDA扫码，直接调用核心逻辑绕过开关校验
        doAddStockIn(stockIn, List.of(detail));
        return stockIn;
    }

    /**
     * 解析批次实际生产结束日期
     * <p>生产完成时间 &gt; 配置完成时间 &gt; 计划生产结束时间</p>
     *
     * @param workOrder 工单
     * @param plan      生产计划，可为空
     * @return 生产结束日期，均缺失时返回 null
     */
    private LocalDate resolveProductionDate(WorkOrder workOrder, ProductionPlan plan) {
        if (workOrder.getProductionCompleteTime() != null) {
            return workOrder.getProductionCompleteTime().toLocalDate();
        }
        if (workOrder.getConfigCompleteTime() != null) {
            return workOrder.getConfigCompleteTime().toLocalDate();
        }
        if (plan != null && plan.getProductionEndTime() != null) {
            return plan.getProductionEndTime().toLocalDate();
        }
        return null;
    }

    /**
     * 更新入库单（含明细）
     * <p>更新主表数据，如果提供了明细则先删除原有明细再重新插入；重新插入前会合并同物料同批号的重复行</p>
     *
     * @param stockIn 入库单主表实体
     * @param details 入库单明细列表，null表示不更新明细，空列表表示清空明细
     */
    @Override
    @Transactional
    public void updateStockIn(StockIn stockIn, List<StockInDetail> details) {
        // 状态流转联动库存：先取原单，处理"已入库→已取消"回滚（需用旧明细），再更新主表与明细
        StockIn existing = stockIn.getInId() == null ? null : stockInMapper.selectById(stockIn.getInId());
        String fromStatus = existing != null ? existing.getInStatus() : null;
        String toStatus = StringUtils.hasText(stockIn.getInStatus())
                ? stockIn.getInStatus() : fromStatus;
        boolean statusChanged = existing != null && toStatus != null
                && !Objects.equals(fromStatus, toStatus);
        if (statusChanged) {
            validateStatusTransition(fromStatus, toStatus);
            if ("已取消".equals(toStatus)) {
                rollbackInboundOnStatusChange(existing, getStockInDetailsByStockInId(existing.getInId()));
            }
        }

        // 更新入库单主表
        stockInMapper.updateById(stockIn);

        // 只有当明确提供了明细数据时才更新明细（null 表示未提供，空列表表示清空）
        if (details != null) {
            // 删除原有明细
            QueryWrapper<StockInDetail> deleteWrapper = new QueryWrapper<>();
            deleteWrapper.eq("in_id", stockIn.getInId());
            stockInDetailMapper.delete(deleteWrapper);

            // 重新插入明细（生产日期取入库日期当天）
            if (!details.isEmpty()) {
                java.time.LocalDate defaultDate = stockIn.getInDate() != null ? stockIn.getInDate().toLocalDate() : java.time.LocalDate.now();
                for (StockInDetail detail : details) {
                    detail.setInId(stockIn.getInId());
                    // 明细未指定仓库时回填单据级仓库，保证合并键与实际入库仓库一致
                    if (detail.getProdUnitId() == null) {
                        detail.setProdUnitId(stockIn.getProdUnitId());
                    }
                    // 成品入库时，明细分类强制设为"成品"
                    if ("成品入库".equals(stockIn.getInType())) {
                        detail.setCategoryName("成品");
                    }
                    fillDefaultDates(detail, defaultDate);
                }
                // 合并同物料同批号的重复明细，保证明细与库存联动口径一致
                List<StockInDetail> mergedDetails = StockInDetailMergeUtils.merge(details);
                for (StockInDetail detail : mergedDetails) {
                    stockInDetailMapper.insert(detail);
                }
            }
        }
        // 如果 details 为 null，不处理明细，保持原样

        // 非已入库改为已入库：用更新后的明细与单据字段联动库存入账
        if (statusChanged && "已入库".equals(toStatus)) {
            applyInboundOnStatusChange(existing, stockIn,
                    getStockInDetailsByStockInId(stockIn.getInId()));
        }
    }

    /**
     * 部分更新入库单（仅更新非null字段）
     * <p>使用UpdateWrapper实现动态字段更新，避免将null值覆盖已有数据</p>
     *
     * @param stockIn 入库单实体，仅非null字段会被更新
     */
    @Override
    @Transactional
    public void partialUpdateStockIn(StockIn stockIn) {
        // 开启"必须PDA扫码入库"时，禁止通过网页端把入库单状态直接改为"已入库"（须走PDA扫码确认）
        if (systemConfigService != null && systemConfigService.isPdaScanRequiredInbound()
                && "已入库".equals(stockIn.getInStatus())) {
            StockIn dbStockIn = baseMapper.selectById(stockIn.getInId());
            if (dbStockIn != null && !"已入库".equals(dbStockIn.getInStatus())) {
                throw new RuntimeException("当前已开启必须PDA扫码入库，不能直接将入库单状态改为已入库");
            }
        }
        // 状态流转联动库存：非已入库→已入库时真正入账，已入库→已取消时回滚库存
        StockIn existing = stockIn.getInId() == null ? null : stockInMapper.selectById(stockIn.getInId());
        if (existing != null && StringUtils.hasText(stockIn.getInStatus())) {
            String fromStatus = existing.getInStatus();
            String toStatus = stockIn.getInStatus();
            if (!Objects.equals(fromStatus, toStatus)) {
                validateStatusTransition(fromStatus, toStatus);
                if ("已入库".equals(toStatus)) {
                    // 以本次提交的非空字段合并原单信息后执行入库联动，保证仓库/类型与更新后一致
                    applyInboundOnStatusChange(existing, stockIn,
                            getStockInDetailsByStockInId(stockIn.getInId()));
                } else if ("已取消".equals(toStatus)) {
                    rollbackInboundOnStatusChange(existing,
                            getStockInDetailsByStockInId(stockIn.getInId()));
                }
            }
        }
        // 构建 UpdateWrapper，只更新非 null 字段
        UpdateWrapper<StockIn> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("in_id", stockIn.getInId());
        
        // 动态添加 SET 子句
        if (stockIn.getInCode() != null) {
            updateWrapper.set("in_code", stockIn.getInCode());
        }
        if (stockIn.getInType() != null) {
            updateWrapper.set("in_type", stockIn.getInType());
        }
        if (stockIn.getProdUnitId() != null) {
            updateWrapper.set("prod_unit_id", stockIn.getProdUnitId());
        }
        if (stockIn.getSupplierId() != null) {
            updateWrapper.set("supplier_id", stockIn.getSupplierId());
        }
        if (stockIn.getRelatedOrder() != null) {
            updateWrapper.set("related_order", stockIn.getRelatedOrder());
        }
        if (stockIn.getInDate() != null) {
            updateWrapper.set("in_date", stockIn.getInDate());
        }
        if (stockIn.getTotalAmount() != null) {
            updateWrapper.set("total_amount", stockIn.getTotalAmount());
        }
        if (stockIn.getInStatus() != null) {
            updateWrapper.set("in_status", stockIn.getInStatus());
        }
        if (stockIn.getRemark() != null) {
            updateWrapper.set("remark", stockIn.getRemark());
        }
        if (stockIn.getUpdatedBy() != null) {
            updateWrapper.set("updated_by", stockIn.getUpdatedBy());
        }
        
        // 执行更新
        boolean updated = this.update(updateWrapper);
        if (!updated) {
            throw new RuntimeException("入库单不存在或未被更新");
        }
    }

    /**
     * 删除入库单（含明细）
     * <p>先删除关联的入库明细，再删除入库单主表</p>
     *
     * @param stockInId 入库单ID
     */
    @Override
    @Transactional
    public void deleteStockIn(Long stockInId) {
        // 删除明细表
        QueryWrapper<StockInDetail> detailWrapper = new QueryWrapper<>();
        detailWrapper.eq("in_id", stockInId);
        stockInDetailMapper.delete(detailWrapper);

        // 删除主表
        stockInMapper.deleteById(stockInId);
    }

    /**
     * 确认入库：草稿 → 已入库
     * <p>校验入库单为草稿状态且有明细，随后调用公共库存服务联动库存表并写入库存流水</p>
     *
     * @param stockInId 入库单ID
     */
    @Override
    @Transactional
    public void confirmStockIn(Long stockInId) {
        StockIn stockIn = stockInMapper.selectById(stockInId);
        if (stockIn == null) {
            throw new RuntimeException("入库单不存在");
        }
        if (!"草稿".equals(stockIn.getInStatus())) {
            throw new RuntimeException("仅草稿状态的入库单可确认");
        }
        List<StockInDetail> details = getStockInDetailsByStockInId(stockInId);
        if (details.isEmpty()) {
            throw new RuntimeException("入库单没有明细，无法确认");
        }
        // 库存联动：更新库存批次并写流水
        stockService.applyInbound(stockIn, details);
        // 更新入库单状态为已入库
        stockIn.setInStatus("已入库");
        stockInMapper.updateById(stockIn);
        // 成品入库确认后回填工单入库时间（与新增即入库口径一致）
        if ("成品入库".equals(stockIn.getInType()) && stockIn.getWorkOrderId() != null
                && stockIn.getInDate() != null) {
            workOrderService.syncWorkOrderTime(stockIn.getWorkOrderId(), "inboundTime", stockIn.getInDate());
        }
    }

    /**
     * 取消入库：已入库 → 已取消
     * <p>校验入库单为已入库状态，随后回滚库存（扣减对应库存批次）并写入调整流水</p>
     *
     * @param stockInId 入库单ID
     */
    @Override
    @Transactional
    public void cancelStockIn(Long stockInId) {
        StockIn stockIn = stockInMapper.selectById(stockInId);
        if (stockIn == null) {
            throw new RuntimeException("入库单不存在");
        }
        if (!"已入库".equals(stockIn.getInStatus())) {
            throw new RuntimeException("仅已入库状态的入库单可取消");
        }
        List<StockInDetail> details = getStockInDetailsByStockInId(stockInId);
        if (details.isEmpty()) {
            throw new RuntimeException("入库单没有明细，无法取消");
        }
        // 库存回滚：扣减库存批次并写调整流水
        stockService.rollbackInbound(stockIn, details);
        // 更新入库单状态为已取消
        stockIn.setInStatus("已取消");
        stockInMapper.updateById(stockIn);
    }

    // endregion

    // region 状态流转库存联动
    // ===================================
    // 状态流转库存联动
    // ===================================

    /**
     * 校验入库单状态流转是否合法
     * <p>
     * 已入库为库存已入账的终态：不能直接改为其他状态（需先取消入库回滚库存）；
     * 已取消的入库单库存已回滚，不能恢复为已入库
     * </p>
     *
     * @param fromStatus 当前状态
     * @param toStatus   目标状态
     */
    private void validateStatusTransition(String fromStatus, String toStatus) {
        if (Objects.equals(fromStatus, toStatus)) {
            return;
        }
        if ("已入库".equals(fromStatus) && !"已取消".equals(toStatus)) {
            throw new RuntimeException("已入库的入库单不能直接修改为「" + toStatus + "」，如需撤销请先取消入库");
        }
        if ("已取消".equals(fromStatus) && "已入库".equals(toStatus)) {
            throw new RuntimeException("已取消的入库单不能恢复为已入库");
        }
    }

    /**
     * 状态改为已入库时联动库存入账
     * <p>与确认入库口径一致：按明细 upsert 库存批次并写库存流水，成品入库回填工单入库时间；
     * 任一步失败抛异常整体回滚，避免出现"状态已入库但库存未增加"的数据不一致</p>
     *
     * @param existing 数据库中的原入库单
     * @param incoming 本次提交的变更字段（可为null）
     * @param details  入库明细列表
     */
    private void applyInboundOnStatusChange(StockIn existing, StockIn incoming, List<StockInDetail> details) {
        if (details == null || details.isEmpty()) {
            throw new RuntimeException("入库单没有明细，无法入库");
        }
        // 合并原单与本次提交的非空字段，作为库存联动口径
        StockIn merged = new StockIn();
        BeanUtils.copyProperties(existing, merged);
        if (incoming != null) {
            if (incoming.getInCode() != null) {
                merged.setInCode(incoming.getInCode());
            }
            if (incoming.getInType() != null) {
                merged.setInType(incoming.getInType());
            }
            if (incoming.getProdUnitId() != null) {
                merged.setProdUnitId(incoming.getProdUnitId());
            }
            if (incoming.getSupplierId() != null) {
                merged.setSupplierId(incoming.getSupplierId());
            }
            if (incoming.getRelatedOrder() != null) {
                merged.setRelatedOrder(incoming.getRelatedOrder());
            }
            if (incoming.getPlanNumber() != null) {
                merged.setPlanNumber(incoming.getPlanNumber());
            }
            if (incoming.getWorkOrderId() != null) {
                merged.setWorkOrderId(incoming.getWorkOrderId());
            }
            if (incoming.getWorkOrderCode() != null) {
                merged.setWorkOrderCode(incoming.getWorkOrderCode());
            }
            if (incoming.getInDate() != null) {
                merged.setInDate(incoming.getInDate());
            }
            if (incoming.getRemark() != null) {
                merged.setRemark(incoming.getRemark());
            }
        }
        stockService.applyInbound(merged, details);
        // 成品入库时回填工单入库时间（与新增/确认入库口径一致）
        if ("成品入库".equals(merged.getInType()) && merged.getWorkOrderId() != null
                && merged.getInDate() != null) {
            workOrderService.syncWorkOrderTime(merged.getWorkOrderId(), "inboundTime", merged.getInDate());
        }
    }

    /**
     * 状态由已入库改为已取消时回滚库存
     * <p>与取消入库口径一致：按明细扣减对应库存批次并写调整流水</p>
     *
     * @param existing 数据库中的原入库单
     * @param details  入库明细列表
     */
    private void rollbackInboundOnStatusChange(StockIn existing, List<StockInDetail> details) {
        if (details == null || details.isEmpty()) {
            throw new RuntimeException("入库单没有明细，无法取消");
        }
        stockService.rollbackInbound(existing, details);
    }

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据入库单号查询入库单
     *
     * @param stockInCode 入库单号
     * @return 入库单实体，不存在则返回null
     */
    @Override
    public StockIn getStockInByCode(String stockInCode) {
        QueryWrapper<StockIn> wrapper = new QueryWrapper<>();
        wrapper.eq("in_code", stockInCode);
        return stockInMapper.selectOne(wrapper);
    }

    /**
     * 查询所有入库单
     *
     * @return 入库单集合
     */
    @Override
    public List<StockIn> getAllStockIns() {
        return stockInMapper.selectList(null);
    }

    /**
     * 根据ID查询入库单
     *
     * @param stockInId 入库单ID
     * @return 入库单实体，不存在则返回null
     */
    @Override
    public StockIn getStockInById(Long stockInId) {
        StockIn stockIn = stockInMapper.selectById(stockInId);
        if (stockIn != null) {
            // 详情与列表口径一致：成品入库按工单回填计划编号/标题与制剂名称
            fillFinishedGoodsRelations(List.of(stockIn));
        }
        return stockIn;
    }

    /**
     * 根据入库单ID查询所有入库明细
     *
     * @param stockInId 入库单ID
     * @return 该入库单下所有明细的集合
     */
    @Override
    public List<StockInDetail> getStockInDetailsByStockInId(Long stockInId) {
        QueryWrapper<StockInDetail> wrapper = new QueryWrapper<>();
        wrapper.eq("in_id", stockInId);
        return stockInDetailMapper.selectList(wrapper);
    }

    /**
     * 新增单条入库明细
     * <p>
     * 自动设置生产日期为当前日期（如果未提供）；若库中已存在同物料同批号（且仓库/状态/日期/货位一致）的明细，
     * 则数量与金额累加到已有明细，不再新增重复行
     * </p>
     *
     * @param detail 入库明细实体
     */
    @Override
    @Transactional
    public void addStockInDetail(StockInDetail detail) {
        // 生产日期/有效期默认值与入库单保持一致，便于同物料同批号明细正确合并
        fillDefaultDates(detail, java.time.LocalDate.now());
        saveDetailsMergingExisting(List.of(detail));
    }

    /**
     * 批量新增入库明细
     * <p>
     * 自动为每条明细设置生产日期为当前日期（如果未提供）；同一批提交内部及与库中已有明细之间
     * 均按同物料同批号合并，避免产生重复明细行
     * </p>
     *
     * @param details 入库明细列表
     */
    @Override
    @Transactional
    public void addStockInDetails(List<StockInDetail> details) {
        if (details == null || details.isEmpty()) {
            return;
        }
        java.time.LocalDate defaultDate = java.time.LocalDate.now();
        for (StockInDetail detail : details) {
            // 生产日期/有效期默认值与入库单保持一致，便于同物料同批号明细正确合并
            fillDefaultDates(detail, defaultDate);
        }
        saveDetailsMergingExisting(details);
    }

    /**
     * 更新入库明细
     * <p>如果更新的生产日期为null，则保留原有值</p>
     *
     * @param detail 入库明细实体
     */
    @Override
    @Transactional
    public void updateStockInDetail(StockInDetail detail) {
        // 如果要更新的 production_date 为 null，先查询原有记录保留原值
        if (detail.getProductionDate() == null) {
            StockInDetail existingDetail = stockInDetailMapper.selectById(detail.getInDetailId());
            if (existingDetail != null && existingDetail.getProductionDate() != null) {
                detail.setProductionDate(existingDetail.getProductionDate());
            } else {
                detail.setProductionDate(java.time.LocalDate.now());
            }
        }
        stockInDetailMapper.updateById(detail);
    }

    /**
     * 删除入库明细
     *
     * @param detailId 入库明细ID
     */
    @Override
    public void deleteStockInDetail(Long detailId) {
        stockInDetailMapper.deleteById(detailId);
    }

    // endregion

    // region 单号生成
    // ===================================
    // 单号生成
    // ===================================

    /**
     * 生成入库单号
     *
     * @return 自动生成的唯一入库单号
     */
    @Override
    public String generateStockInCode() {
        // 调用序列号生成服务获取入库单号
        return sequenceService.generateStockInCode();
    }

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询入库单（支持多条件组合查询和时间范围筛选）
     *
     * @param stockIn           查询条件实体
     * @param createdTimeStart  创建时间起始值（含）
     * @param createdTimeEnd    创建时间结束值（含）
     * @param updatedTimeStart  更新时间起始值（含）
     * @param updatedTimeEnd    更新时间结束值（含）
     * @param startDate         入库日期起始值（含）
     * @param endDate           入库日期结束值（含）
     * @param pageIndex         页码，从0开始
     * @param pageSize          每页数量
     * @return 入库单分页结果
     */
    @Override
    public Page<StockIn> queryStockIns(StockIn stockIn, LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd, LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd, LocalDate startDate, LocalDate endDate, int pageIndex, int pageSize) {
        // 将页码从0开始转换为1开始
        int actualPageIndex = pageIndex + 1;

        Page<StockIn> page = new Page<>(actualPageIndex, pageSize);
        QueryWrapper<StockIn> wrapper = new QueryWrapper<>();

        if (stockIn.getInId() != null) {
            wrapper.eq("in_id", stockIn.getInId());
        }
        if (StringUtils.hasText(stockIn.getInCode())) {
            wrapper.like("in_code", stockIn.getInCode());
        }
        if (stockIn.getProdUnitId() != null) {
            wrapper.eq("prod_unit_id", stockIn.getProdUnitId());
        }
        if (stockIn.getSupplierId() != null) {
            wrapper.eq("supplier_id", stockIn.getSupplierId());
        }
        if (StringUtils.hasText(stockIn.getRelatedOrder())) {
            wrapper.like("related_order", stockIn.getRelatedOrder());
        }
        // 创建时间范围查询
        if (createdTimeStart != null) {
            wrapper.ge("created_time", createdTimeStart);
        }
        if (createdTimeEnd != null) {
            wrapper.le("created_time", createdTimeEnd);
        }
        // 更新时间范围查询
        if (updatedTimeStart != null) {
            wrapper.ge("updated_time", updatedTimeStart);
        }
        if (updatedTimeEnd != null) {
            wrapper.le("updated_time", updatedTimeEnd);
        }
        // 创建人和更新人查询
        if (stockIn.getCreatedBy() != null) {
            wrapper.eq("created_by", stockIn.getCreatedBy());
        }
        if (stockIn.getUpdatedBy() != null) {
            wrapper.eq("updated_by", stockIn.getUpdatedBy());
        }
        // 入库类型查询
        if (stockIn.getInType() != null) {
            wrapper.eq("in_type", stockIn.getInType());
        }
        // 入库状态查询
        if (StringUtils.hasText(stockIn.getInStatus())) {
            wrapper.eq("in_status", stockIn.getInStatus());
        }
        // 入库日期范围查询（按整天含端点：起始00:00:00，结束23:59:59）
        if (startDate != null) {
            wrapper.ge("in_date", startDate.atStartOfDay());
        }
        if (endDate != null) {
            wrapper.le("in_date", endDate.atTime(23, 59, 59));
        }
        
        // 按编号倒序排列
        wrapper.orderByDesc("in_code");

        Page<StockIn> result = stockInMapper.selectPage(page, wrapper);

        // 批量解析关联制剂名称（通过 related_order 关联 acceptance_order.acceptance_code）
        if (!result.getRecords().isEmpty()) {
            Map<String, String> preparationNameMap = loadPreparationNameMap(result.getRecords());
            for (StockIn record : result.getRecords()) {
                if (StringUtils.hasText(record.getRelatedOrder())) {
                    // 命中验收单才覆盖，避免成品入库（关联单号为工单号）把工单回填的名称冲成 null
                    String preparationName = preparationNameMap.get(record.getRelatedOrder());
                    if (StringUtils.hasText(preparationName)) {
                        record.setPreparationName(preparationName);
                    }
                }
            }
            // 成品入库按工单回填计划编号/标题与制剂名称（related_order 存工单号，无法按验收单反查）
            fillFinishedGoodsRelations(result.getRecords());
        }

        return result;
    }

    // endregion

    // region 明细默认值与合并
    // ===================================
    // 明细默认值与合并
    // ===================================

    /**
     * 补齐入库明细的生产日期与有效期默认值
     * <p>生产日期为空时取入库日期当天；有效期为空时默认生产日期后一年</p>
     *
     * @param detail      入库明细
     * @param defaultDate 默认生产日期
     */
    private void fillDefaultDates(StockInDetail detail, LocalDate defaultDate) {
        if (detail.getProductionDate() == null) {
            detail.setProductionDate(defaultDate);
        }
        if (detail.getExpiryDate() == null && detail.getProductionDate() != null) {
            detail.setExpiryDate(detail.getProductionDate().plusYears(1));
        }
    }

    /**
     * 保存入库明细并与库中已有明细合并
     * <p>
     * 处理顺序：先合并本次提交内部的重复行，再按入库单ID分组与库中已有明细比对；
     * 命中同物料同批号（且仓库/状态/日期/货位一致）的已有明细时数量金额累加并更新，
     * 未命中则新增。未指定入库单ID的明细仅做批内合并后直接新增
     * </p>
     *
     * @param details 待保存的入库明细列表
     */
    private void saveDetailsMergingExisting(List<StockInDetail> details) {
        if (details == null || details.isEmpty()) {
            return;
        }
        // 1. 合并本次提交内部的重复行（同一批提交可能包含同物料同批号的多行）
        List<StockInDetail> mergedDetails = StockInDetailMergeUtils.merge(details);

        // 2. 按入库单ID分组，未指定入库单的明细单独收集
        List<StockInDetail> withoutInId = new ArrayList<>();
        Map<Long, List<StockInDetail>> groupedByInId = new LinkedHashMap<>();
        for (StockInDetail detail : mergedDetails) {
            if (detail.getInId() == null) {
                withoutInId.add(detail);
            } else {
                groupedByInId.computeIfAbsent(detail.getInId(), key -> new ArrayList<>()).add(detail);
            }
        }
        for (StockInDetail detail : withoutInId) {
            stockInDetailMapper.insert(detail);
        }

        // 3. 与库中已有明细比对：命中合并键则累加更新，否则新增
        for (Map.Entry<Long, List<StockInDetail>> entry : groupedByInId.entrySet()) {
            List<StockInDetail> existingDetails = stockInDetailMapper.selectList(
                    new QueryWrapper<StockInDetail>().eq("in_id", entry.getKey()));
            for (StockInDetail incoming : entry.getValue()) {
                StockInDetail target = existingDetails.stream()
                        .filter(existing -> StockInDetailMergeUtils.isSameMergeKey(existing, incoming))
                        .findFirst()
                        .orElse(null);
                if (target != null) {
                    StockInDetailMergeUtils.accumulate(target, incoming);
                    stockInDetailMapper.updateById(target);
                } else {
                    stockInDetailMapper.insert(incoming);
                    existingDetails.add(incoming);
                }
            }
        }
    }

    // endregion

    // region 带子表关联查询
    // ===================================
    // 带子表关联查询
    // ===================================

    /**
     * 查询入库单列表并关联入库明细信息
     * <p>先分页查询入库单主表数据，再批量查询关联的入库明细</p>
     *
     * @param stockIn           查询条件实体
     * @param createdTimeStart  创建时间起始值（含）
     * @param createdTimeEnd    创建时间结束值（含）
     * @param updatedTimeStart  更新时间起始值（含）
     * @param updatedTimeEnd    更新时间结束值（含）
     * @param startDate         入库日期起始值（含）
     * @param endDate           入库日期结束值（含）
     * @param pageNum           页码，从0开始
     * @param pageSize          每页数量
     * @return 带子表关联数据的入库单分页结果
     */
    @Override
    public PagedResult<StockInWithDetailsDto> searchWithDetails(StockIn stockIn, LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd, LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd, LocalDate startDate, LocalDate endDate, int pageNum, int pageSize) {
        // 查询入库单主表分页数据
        Page<StockIn> parentPage = queryStockIns(stockIn, createdTimeStart, createdTimeEnd, updatedTimeStart, updatedTimeEnd, startDate, endDate, pageNum, pageSize);
        List<StockIn> parents = parentPage.getRecords();

        PagedResult<StockInWithDetailsDto> result = new PagedResult<>();
        if (parents.isEmpty()) {
            result.setItems(List.of());
            result.setTotalCount(parentPage.getTotal());
            result.setPageIndex(pageNum);
            result.setPageSize(pageSize);
            return result;
        }

        // 批量查询关联的入库明细
        List<Long> parentIds = parents.stream().map(StockIn::getInId).collect(Collectors.toList());
        QueryWrapper<StockInDetail> wrapper = new QueryWrapper<>();
        wrapper.in("in_id", parentIds);
        List<StockInDetail> allDetails = stockInDetailMapper.selectList(wrapper);
        Map<Long, List<StockInDetail>> detailsMap = allDetails.stream()
                .collect(Collectors.groupingBy(StockInDetail::getInId));

        // 批量解析操作人/更新人姓名与仓库名称
        Map<Long, User> userMap = loadUserMap(parents);
        Map<Long, ProductionUnit> unitMap = loadProductionUnitMap(parents);

        // 批量解析关联制剂名称（通过 related_order 关联 acceptance_order.acceptance_code）
        Map<String, String> preparationNameMap = loadPreparationNameMap(parents);

        // 组装带子表数据的DTO
        List<StockInWithDetailsDto> dtos = parents.stream().map(parent -> {
            StockInWithDetailsDto dto = new StockInWithDetailsDto();
            BeanUtils.copyProperties(parent, dto);
            dto.setDetails(detailsMap.getOrDefault(parent.getInId(), List.of()));
            // 回填关联制剂名称：命中验收单才覆盖，成品入库名称已在 queryStockIns 中按工单回填
            if (StringUtils.hasText(parent.getRelatedOrder())) {
                String preparationName = preparationNameMap.get(parent.getRelatedOrder());
                if (StringUtils.hasText(preparationName)) {
                    dto.setPreparationName(preparationName);
                }
            }
            // 回填操作人姓名/更新人姓名（取userName，空则回退userAccount）
            if (parent.getCreatedBy() != null) {
                User creator = userMap.get(parent.getCreatedBy());
                if (creator != null) {
                    dto.setCreatedByName(StringUtils.hasText(creator.getUserName())
                            ? creator.getUserName() : creator.getUserAccount());
                }
            }
            if (parent.getUpdatedBy() != null) {
                User updater = userMap.get(parent.getUpdatedBy());
                if (updater != null) {
                    dto.setUpdatedByName(StringUtils.hasText(updater.getUserName())
                            ? updater.getUserName() : updater.getUserAccount());
                }
            }
            // 回填仓库名称
            if (parent.getProdUnitId() != null) {
                ProductionUnit unit = unitMap.get(parent.getProdUnitId());
                if (unit != null) {
                    dto.setWarehouseName(unit.getProdUnitName());
                }
            }
            return dto;
        }).collect(Collectors.toList());

        result.setItems(dtos);
        result.setTotalCount(parentPage.getTotal());
        result.setPageIndex(pageNum);
        result.setPageSize(pageSize);
        return result;
    }

    /**
     * 批量加载操作人/更新人用户映射（按用户ID索引）
     *
     * @param parents 入库单列表
     * @return 用户ID到用户实体的映射，无数据时返回空映射
     */
    private Map<Long, User> loadUserMap(List<StockIn> parents) {
        List<Long> userIds = parents.stream()
                .flatMap(p -> java.util.stream.Stream.of(p.getCreatedBy(), p.getUpdatedBy()))
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getUserId, u -> u, (a, b) -> a));
    }

    /**
     * 批量加载仓库名称映射（按生产单位ID索引）
     *
     * @param parents 入库单列表
     * @return 生产单位ID到生产单位实体的映射，无数据时返回空映射
     */
    private Map<Long, ProductionUnit> loadProductionUnitMap(List<StockIn> parents) {
        List<Long> unitIds = parents.stream()
                .map(StockIn::getProdUnitId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (unitIds.isEmpty()) {
            return Map.of();
        }
        return productionUnitMapper.selectBatchIds(unitIds).stream()
                .collect(Collectors.toMap(ProductionUnit::getProdUnitId, u -> u, (a, b) -> a));
    }

    /**
     * 批量加载关联制剂名称映射（通过入库单 related_order 关联验收单 acceptance_code）
     *
     * @param parents 入库单列表
     * @return 验收单号到制剂名称的映射，无数据时返回空映射
     */
    private Map<String, String> loadPreparationNameMap(List<StockIn> parents) {
        List<String> acceptanceCodes = parents.stream()
                .map(StockIn::getRelatedOrder)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (acceptanceCodes.isEmpty()) {
            return Map.of();
        }
        QueryWrapper<AcceptanceOrder> wrapper = new QueryWrapper<>();
        wrapper.in("acceptance_code", acceptanceCodes);
        wrapper.select("acceptance_code", "preparation_name");
        return acceptanceOrderMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(
                        AcceptanceOrder::getAcceptanceCode,
                        a -> a.getPreparationName() != null ? a.getPreparationName() : "",
                        (a, b) -> a));
    }

    // endregion

    // region 成品入库关联信息回填
    // ===================================
    // 成品入库关联信息回填
    // ===================================

    /**
     * 回填成品入库单的关联计划编号/标题与制剂名称
     * <p>
     * 成品自动入库单的 related_order 存工单号，无法按验收单号反查制剂；
     * 计划编号在工单上也不是表字段，因此统一按 work_order_id 关联工单与生产计划回填。
     * 仅填充为空的字段，不覆盖单据已存的值，不回写数据库。
     * </p>
     *
     * @param records 入库单列表
     */
    private void fillFinishedGoodsRelations(List<StockIn> records) {
        List<Long> workOrderIds = records.stream()
                .filter(r -> "成品入库".equals(r.getInType()))
                .map(StockIn::getWorkOrderId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (workOrderIds.isEmpty()) {
            return;
        }
        Map<Long, WorkOrder> workOrderMap = workOrderMapper.selectBatchIds(workOrderIds).stream()
                .collect(Collectors.toMap(WorkOrder::getWorkOrderId, w -> w, (a, b) -> a));
        Set<Long> planIds = workOrderMap.values().stream()
                .map(WorkOrder::getPlanId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // 生产计划主键为 Integer，统一按 Long 建索引，便于用工单 planId（Long）查找
        Map<Long, ProductionPlan> planMap = planIds.isEmpty() ? Map.of()
                : productionPlanMapper.selectBatchIds(planIds).stream()
                    .collect(Collectors.toMap(p -> p.getId().longValue(), p -> p, (a, b) -> a));

        for (StockIn record : records) {
            if (!"成品入库".equals(record.getInType()) || record.getWorkOrderId() == null) {
                continue;
            }
            WorkOrder workOrder = workOrderMap.get(record.getWorkOrderId());
            if (workOrder == null) {
                continue;
            }
            ProductionPlan plan = workOrder.getPlanId() == null ? null : planMap.get(workOrder.getPlanId());
            // 计划编号只能从 production_plan 取，工单上的 planNumber 仅作查询参数
            if (!StringUtils.hasText(record.getPlanNumber())) {
                record.setPlanNumber(plan != null ? plan.getPlanNumber() : null);
            }
            if (!StringUtils.hasText(record.getPlanTitle())) {
                record.setPlanTitle(plan != null && StringUtils.hasText(plan.getPlanName())
                        ? plan.getPlanName() : workOrder.getPlanName());
            }
            if (!StringUtils.hasText(record.getPreparationName())) {
                record.setPreparationName(workOrder.getPreparationName());
            }
        }
    }

    // endregion
}
