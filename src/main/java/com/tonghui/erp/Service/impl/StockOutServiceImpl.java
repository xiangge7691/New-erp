package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Stock.AvailableBatchDto;
import com.tonghui.erp.Common.Dto.Stock.BatchOutboundItemDto;
import com.tonghui.erp.Common.Dto.Stock.BatchOutboundRequest;
import com.tonghui.erp.Common.Dto.Stock.PlanDetailItemDto;
import com.tonghui.erp.Common.Dto.Stock.StockOutWithDetailsDto;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationFormula;
import com.tonghui.erp.Data.Entity.SalesOrder;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.StockOut;
import com.tonghui.erp.Data.Entity.StockOutDetail;
import com.tonghui.erp.Data.mapper.PreparationFormulaMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.ProductionPlanMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.SalesOrderMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import com.tonghui.erp.Data.mapper.StockOutMapper;
import com.tonghui.erp.Data.mapper.StockOutDetailMapper;
import com.tonghui.erp.Service.StockOutService;
import com.tonghui.erp.Service.StockService;
import com.tonghui.erp.Service.ProductionPlanService;
import com.tonghui.erp.Service.SystemConfigService;

import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 出库单业务实现类
 * <p>
 * 实现StockOutService接口，提供出库单相关的业务逻辑处理，包括出库单及明细的增删改查、
 * 部分更新、单号自动生成、高级查询、带子表关联查询等功能的具体实现
 * </p>
 *
 */
@Service
public class StockOutServiceImpl extends ServiceImpl<StockOutMapper, StockOut> implements StockOutService {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /** 出库单数据访问层 */
    private final StockOutMapper stockOutMapper;

    /** 出库单明细数据访问层 */
    private final StockOutDetailMapper stockOutDetailMapper;

    /** 序列号生成服务，用于自动生成出库单号 */
    private final SequenceServiceImpl sequenceService;

    /** 库存服务，用于出库确认时的库存联动 */
    private final StockService stockService;

    /** 生产计划数据访问层，用于批量出库按处方查询 */
    private final ProductionPlanMapper productionPlanMapper;

    /** 生产计划服务，出库确认时回写出库时间并刷新计划状态 */
    private final ProductionPlanService productionPlanService;

    /** 制剂处方数据访问层，用于批量出库按处方查询 */
    private final PreparationFormulaMapper preparationFormulaMapper;

    /** 制剂数据访问层，用于查询制剂名称 */
    private final PreparationMapper preparationMapper;

    /** 库存数据访问层，用于匹配可用库存批次 */
    private final StockMapper stockMapper;

    /** 成品出库台账数据访问层，用于通过 relatedOrder 回填制剂名称 */
    private final SalesOrderMapper salesOrderMapper;

    /** 生产单位数据访问层，用于仓库名称映射 */
    @Autowired
    private ProductionUnitMapper productionUnitMapper;

    /** 入库单数据访问层，用于关联入库单号查询 */
    @Autowired
    private StockInMapper stockInMapper;

    /** 用户数据访问层，用于操作人姓名映射 */
    @Autowired
    private com.tonghui.erp.Data.mapper.UserMapper userMapper;

    /** 系统配置服务，读取"必须PDA扫码出库"开关 */
    @Autowired
    private SystemConfigService systemConfigService;

    /**
     * 构造函数注入依赖
     *
     * @param stockOutMapper            出库单数据访问层
     * @param stockOutDetailMapper      出库单明细数据访问层
     * @param sequenceService           序列号生成服务
     * @param stockService              库存服务
     * @param productionPlanMapper      生产计划数据访问层
     * @param preparationFormulaMapper  制剂处方数据访问层
     * @param preparationMapper         制剂数据访问层
     * @param stockMapper               库存数据访问层
     * @param productionPlanService     生产计划服务
     * @param salesOrderMapper          成品出库台账数据访问层
     */
    @Autowired
    public StockOutServiceImpl(StockOutMapper stockOutMapper,
                               StockOutDetailMapper stockOutDetailMapper,
                               SequenceServiceImpl sequenceService,
                               StockService stockService,
                               ProductionPlanMapper productionPlanMapper,
                               PreparationFormulaMapper preparationFormulaMapper,
                               PreparationMapper preparationMapper,
                               StockMapper stockMapper,
                               ProductionPlanService productionPlanService,
                               SalesOrderMapper salesOrderMapper) {
        this.stockOutMapper = stockOutMapper;
        this.stockOutDetailMapper = stockOutDetailMapper;
        this.sequenceService = sequenceService;
        this.stockService = stockService;
        this.productionPlanMapper = productionPlanMapper;
        this.preparationFormulaMapper = preparationFormulaMapper;
        this.preparationMapper = preparationMapper;
        this.stockMapper = stockMapper;
        this.productionPlanService = productionPlanService;
        this.salesOrderMapper = salesOrderMapper;
    }

    // endregion

    // region 基础CRUD操作
    // ===================================
    // 基础CRUD操作
    // ===================================

    /**
     * 新增出库单（含明细）并直接生效出库
     * <p>
     * 自动生成出库单号（如果未提供），保存主表和明细数据后立即扣减库存批次并写入库存流水。
     * 逐条校验库存是否充足，任一明细库存不足（如"xx库存不足"）即抛出异常，
     * 整个事务回滚（单据、明细、库存均不落库），保证原子性
     * </p>
     *
     * @param stockOut 出库单主表实体
     * @param details  出库单明细列表，不可为空（须携带stockId定位库存批次）
     */
    @Override
    @Transactional
    public void addStockOut(StockOut stockOut, List<StockOutDetail> details) {
        // 开启"必须PDA扫码出库"时，禁止网页端直接出库（PDA 扫码确认走 confirmStockOut，不经过本入口）
        if (systemConfigService != null && systemConfigService.isPdaScanRequiredOutbound()) {
            throw new RuntimeException("当前已开启必须PDA扫码出库，请在PDA端逐条扫码并签名确认出库");
        }
        // 校验明细不能为空（添加即出库，无明细无法联动库存）
        if (details == null || details.isEmpty()) {
            throw new RuntimeException("出库单没有明细，无法出库");
        }

        // 自动生成出库单号（如果未提供）
        if (!StringUtils.hasText(stockOut.getOutCode())) {
            stockOut.setOutCode(sequenceService.generateStockOutCode());
        }
        // 明细补充仓库、物品类型与来源入库单号：明细可来自不同仓库（prod_unit_id 允许不同）
        for (StockOutDetail detail : details) {
            // 通过 stockId 查库存记录，补充仓库和来源入库单号
            if (detail.getStockId() != null) {
                Stock stock = stockMapper.selectById(detail.getStockId());
                if (stock != null) {
                    if (detail.getProdUnitId() == null) {
                        detail.setProdUnitId(stock.getProdUnitId());
                    }
                    // 自动填充来源入库单号
                    if (!StringUtils.hasText(detail.getRelatedInCode()) && stock.getStockInId() != null) {
                        StockIn stockIn = stockInMapper.selectById(stock.getStockInId());
                        if (stockIn != null) {
                            detail.setRelatedInCode(stockIn.getInCode());
                        }
                    }
                    // 物品类型以库存批次为准（成品为 preparation），避免成品被误记为物料
                    detail.setItemType(resolveItemType(stock, detail));
                }
            }
            if (detail.getItemType() == null) {
                detail.setItemType("material");
            }
        }
        // 主表仓库缺失时取第一条明细的仓库（跨仓库出库时主表仅作汇总展示）
        if (stockOut.getProdUnitId() == null) {
            stockOut.setProdUnitId(details.stream()
                    .map(StockOutDetail::getProdUnitId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null));
        }
        if (stockOut.getProdUnitId() == null) {
            throw new RuntimeException("无法确定出库仓库，请携带 prodUnitId");
        }
        // 添加即生效：直接置为已出库状态，无需草稿确认流程
        stockOut.setOutStatus("已出库");

        // 保存出库单主表
        stockOutMapper.insert(stockOut);

        // 保存明细表
        for (StockOutDetail detail : details) {
            detail.setOutId(stockOut.getOutId());
            stockOutDetailMapper.insert(detail);
        }

        // 库存联动：逐条校验库存充足并扣减库存批次写流水（库存不足抛异常整体回滚）
        stockService.applyOutbound(stockOut, details);
        // 出库创建即已出库，回写关联生产计划的出库时间并刷新状态
        syncPlanOutboundTime(stockOut);
        // 状态同步：回写关联成品出库台账状态为"已出库"，并回填出库批号
        syncSalesOrderStatus(stockOut, "已出库", details);
    }

    /**
     * 创建草稿出库单（不扣库存，等待库管确认）
     * <p>
     * 用于成品出库台账联动创建，仅保存出库单主表，状态为"草稿"，
     * 不创建明细、不扣减库存。库管需在出库管理页面添加明细并确认后才扣减库存
     * </p>
     *
     * @param stockOut 出库单实体（需设置 outType, customerId, relatedOrder, outDate, totalAmount）
     * @return 创建后的出库单（含自动生成的outCode和ID）
     */
    @Override
    @Transactional
    public StockOut createDraftOutbound(StockOut stockOut) {
        // 自动生成出库单号（如果未提供）
        if (!StringUtils.hasText(stockOut.getOutCode())) {
            stockOut.setOutCode(sequenceService.generateStockOutCode());
        }
        // 设置初始状态为草稿
        stockOut.setOutStatus("草稿");
        // 保存出库单主表（无明细，不扣库存）
        stockOutMapper.insert(stockOut);
        return stockOut;
    }

    /**
     * 创建草稿出库单并同时创建出库明细（不扣库存，等待库管确认）
     * <p>
     * 在保存出库单主表的同时，根据明细携带的制剂编码自动匹配库存批次并填充stockId后写入出库明细，
     * 保证明细的stock_id不为空（表结构约束）。若匹配不到对应库存批次则抛出异常
     * </p>
     *
     * @param stockOut 出库单实体（需设置 outType, customerId, relatedOrder, outDate, totalAmount）
     * @param detail   出库明细（需设置 itemType/itemCode/itemName/batchNumber/quantity/unitPrice/amount）
     * @return 创建后的出库单（含自动生成的outCode和ID）
     */
    @Override
    @Transactional
    public StockOut createDraftOutbound(StockOut stockOut, StockOutDetail detail) {
        // 先创建草稿出库单主表
        StockOut draft = createDraftOutbound(stockOut);

        // 校验明细的制剂编码必填（用于匹配库存批次）
        if (detail == null || !StringUtils.hasText(detail.getItemCode())) {
            throw new RuntimeException("出库明细缺少制剂编码(itemCode)，无法匹配库存批次");
        }

        // 根据制剂编码匹配可用库存批次（FIFO排序，取最早入库的合格批次）
        // 注意：库存表中同一制剂可能item_type为material或preparation，这里仅按item_code匹配即可唯一定位
        QueryWrapper<Stock> stockWrapper = new QueryWrapper<>();
        stockWrapper.eq("item_code", detail.getItemCode());
        stockWrapper.eq("is_deleted", 0);
        // 零库存批次保留用于流水追溯，不参与出库匹配
        stockWrapper.gt("quantity", 0);
        stockWrapper.orderByAsc("created_time");
        List<Stock> stocks = stockMapper.selectList(stockWrapper);
        if (stocks.isEmpty()) {
            throw new RuntimeException("制剂编码[" + detail.getItemCode() + "]无可用库存批次");
        }

        // 优先匹配批号一致的批次，否则取第一条
        Stock matched = stocks.stream()
                .filter(s -> detail.getBatchNumber() != null
                        && detail.getBatchNumber().equals(s.getBatchNumber()))
                .findFirst()
                .orElse(stocks.get(0));

        // 填充库存批次信息到明细
        detail.setStockId(matched.getStockId());
        detail.setProdUnitId(matched.getProdUnitId());
        detail.setOutId(draft.getOutId());
        // 补全批次号：明细未携带批号时使用库存批次号
        if (!StringUtils.hasText(detail.getBatchNumber())) {
            detail.setBatchNumber(matched.getBatchNumber());
        }
        // 补全分类和单位：明细未携带时使用库存批次信息（category_name列无默认值，必须非null）
        if (!StringUtils.hasText(detail.getCategoryName())) {
            detail.setCategoryName(StringUtils.hasText(matched.getCategoryName())
                    ? matched.getCategoryName() : "成品");
        }
        if (!StringUtils.hasText(detail.getUnitName())) {
            detail.setUnitName(matched.getUnitName());
        }
        // 物品类型以库存批次为准（成品为 preparation），避免成品被误记为物料
        if (detail.getItemType() == null) {
            detail.setItemType(resolveItemType(matched, detail));
        }
        stockOutDetailMapper.insert(detail);

        return draft;
    }

    /**
     * 创建草稿出库单并批量创建出库明细（不扣库存）
     * <p>
     * 用于生产领料发料联动：保存出库单主表与多条明细，状态固定为“草稿”。
     * 明细未携带 stockId 时按物料编码 + 批号（可选）+ 合格状态 + FIFO 自动匹配库存批次，
     * 并校验所选批次库存充足；本方法仅落单，不调用库存扣减，仓库确认后再扣库存。
     * </p>
     *
     * @param stockOut 出库单主表
     * @param details  出库明细列表
     * @return 创建后的草稿出库单
     */
    @Override
    @Transactional
    public StockOut createDraftOutboundWithDetails(StockOut stockOut, List<StockOutDetail> details) {
        if (stockOut == null) {
            throw new IllegalArgumentException("出库单不能为空");
        }
        if (details == null || details.isEmpty()) {
            throw new IllegalArgumentException("出库明细不能为空");
        }
        if (!StringUtils.hasText(stockOut.getOutCode())) {
            stockOut.setOutCode(sequenceService.generateStockOutCode());
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        for (StockOutDetail detail : details) {
            if (detail == null) {
                throw new IllegalArgumentException("出库明细不能为空");
            }
            if (detail.getQuantity() == null || detail.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("出库数量必须大于0: " + detail.getItemName());
            }

            // 定位库存批次：优先使用指定 stockId，否则按物料编码 + 批号 FIFO 匹配
            Stock stock;
            if (detail.getStockId() != null) {
                stock = stockMapper.selectById(detail.getStockId());
                if (stock == null) {
                    throw new IllegalArgumentException("库存批次不存在: " + detail.getItemName());
                }
                if (stock.getQuantity() == null || stock.getQuantity().compareTo(detail.getQuantity()) < 0) {
                    throw new IllegalArgumentException("库存不足: " + detail.getItemName()
                            + "（当前 " + (stock.getQuantity() == null ? "0" : stock.getQuantity().toPlainString())
                            + "，需出库 " + detail.getQuantity().toPlainString() + "）");
                }
                if (stock.getStockStatus() != null
                        && !"合格".equals(String.valueOf(stock.getStockStatus()))) {
                    throw new IllegalArgumentException("库存批次状态不是合格，不能出库: " + detail.getItemName()
                            + "（批次 " + stock.getBatchNumber() + "）");
                }
                if (stock.getExpiryDate() != null && stock.getExpiryDate().isBefore(LocalDate.now())) {
                    throw new IllegalArgumentException("库存批次已过期，不能出库: " + detail.getItemName()
                            + "（批次 " + stock.getBatchNumber() + "）");
                }
            } else {
                stock = resolveStockForDraft(detail);
                if (stock == null) {
                    throw new IllegalArgumentException("物料[" + detail.getItemName()
                            + "]无可用库存批次或批次库存不足，无法生成出库明细");
                }
                detail.setStockId(stock.getStockId());
            }

            // 明细基础信息补全：以库存批次为准，避免 category_name / unit_name 为空导致写入失败
            detail.setProdUnitId(stock.getProdUnitId());
            if (!StringUtils.hasText(detail.getItemCode())) {
                detail.setItemCode(stock.getItemCode());
            }
            if (!StringUtils.hasText(detail.getItemName())) {
                detail.setItemName(stock.getItemName());
            }
            if (!StringUtils.hasText(detail.getCategoryName())) {
                detail.setCategoryName(StringUtils.hasText(stock.getCategoryName()) ? stock.getCategoryName() : "物料");
            }
            if (!StringUtils.hasText(detail.getUnitName())) {
                detail.setUnitName(stock.getUnitName());
            }
            if (!StringUtils.hasText(detail.getBatchNumber())) {
                detail.setBatchNumber(stock.getBatchNumber());
            }
            if (detail.getUnitPrice() == null) {
                detail.setUnitPrice(stock.getUnitPrice());
            }
            if (detail.getAmount() == null && detail.getUnitPrice() != null) {
                detail.setAmount(detail.getQuantity().multiply(detail.getUnitPrice()).setScale(2, RoundingMode.HALF_UP));
            }
            if (detail.getItemType() == null) {
                // 物品类型以库存批次为准（成品为 preparation），避免成品被误记为物料
                detail.setItemType(resolveItemType(stock, detail));
            }
            if (detail.getIsDeleted() == null) {
                detail.setIsDeleted(0);
            }
            if (detail.getVersion() == null) {
                detail.setVersion(1);
            }
            // 来源入库单号（便于出库列表展示）
            if (!StringUtils.hasText(detail.getRelatedInCode()) && stock.getStockInId() != null) {
                StockIn stockIn = stockInMapper.selectById(stock.getStockInId());
                if (stockIn != null) {
                    detail.setRelatedInCode(stockIn.getInCode());
                }
            }
            totalAmount = totalAmount.add(detail.getAmount() != null ? detail.getAmount() : BigDecimal.ZERO);
        }

        // 主表默认值
        stockOut.setOutStatus("草稿");
        if (stockOut.getOutDate() == null) {
            stockOut.setOutDate(LocalDateTime.now());
        }
        if (stockOut.getProdUnitId() == null) {
            stockOut.setProdUnitId(details.stream()
                    .map(StockOutDetail::getProdUnitId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null));
        }
        if (stockOut.getProdUnitId() == null) {
            throw new IllegalArgumentException("无法确定出库仓库，请携带 prodUnitId");
        }
        if (stockOut.getTotalAmount() == null) {
            stockOut.setTotalAmount(totalAmount);
        }

        // 仅保存主表与明细，不扣减库存
        stockOutMapper.insert(stockOut);
        for (StockOutDetail detail : details) {
            detail.setOutId(stockOut.getOutId());
            stockOutDetailMapper.insert(detail);
        }
        return stockOut;
    }

    /**
     * 按物料编码查询合格可用库存批次（FIFO 排序）
     *
     * @param materialCode 物料编码
     * @param requiredQty  应发数量（用于计算批次金额，可为空）
     * @return 可用库存批次列表
     */
    @Override
    public List<AvailableBatchDto> getAvailableBatchesByMaterialCode(String materialCode, BigDecimal requiredQty) {
        if (!StringUtils.hasText(materialCode)) {
            return List.of();
        }
        return findAvailableBatches(materialCode, requiredQty);
    }

    /**
     * 解析出库明细的物品类型
     * <p>
     * 以库存批次为准：优先取库存 itemType；其次按分类判断（成品→preparation）；
     * 再回退明细自带值；最后兜底 material。
     * 用于报损出库等允许选择成品的场景，避免成品明细被误记为物料。
     * </p>
     *
     * @param stock  库存批次（可空）
     * @param detail 出库明细（可空，用于分类与自带值兜底）
     * @return 物品类型：material/preparation
     */
    private String resolveItemType(Stock stock, StockOutDetail detail) {
        if (stock != null && stock.getItemType() != null
                && StringUtils.hasText(String.valueOf(stock.getItemType()))) {
            return String.valueOf(stock.getItemType());
        }
        String categoryName = detail != null && StringUtils.hasText(detail.getCategoryName())
                ? detail.getCategoryName()
                : (stock != null ? stock.getCategoryName() : null);
        if (StringUtils.hasText(categoryName) && "成品".equals(categoryName.trim())) {
            return "preparation";
        }
        if (detail != null && detail.getItemType() != null
                && StringUtils.hasText(String.valueOf(detail.getItemType()))) {
            return String.valueOf(detail.getItemType());
        }
        return "material";
    }

    /**
     * 为草稿出库明细匹配可用库存批次
     * <p>
     * 按物料编码 + 批号（可选）+ 合格状态 + 未过期 + 库存充足筛选，按入库时间 FIFO 取第一条满足数量的批次
     * </p>
     *
     * @param detail 出库明细
     * @return 匹配到的库存批次，未匹配到返回 null
     */
    private Stock resolveStockForDraft(StockOutDetail detail) {
        if (!StringUtils.hasText(detail.getItemCode())) {
            return null;
        }
        QueryWrapper<Stock> wrapper = new QueryWrapper<>();
        wrapper.eq("item_code", detail.getItemCode());
        wrapper.eq("stock_status", "合格");
        wrapper.gt("quantity", 0);
        wrapper.and(w -> w.isNull("expiry_date").or().ge("expiry_date", LocalDate.now()));
        if (StringUtils.hasText(detail.getBatchNumber())) {
            wrapper.eq("batch_number", detail.getBatchNumber());
        }
        wrapper.orderByAsc("created_time");
        wrapper.orderByAsc("stock_id");
        List<Stock> stocks = stockMapper.selectList(wrapper);
        return stocks.stream()
                .filter(s -> s.getQuantity() != null && s.getQuantity().compareTo(detail.getQuantity()) >= 0)
                .findFirst()
                .orElse(null);
    }

    /**
     * 更新出库单（含明细）
     * <p>更新主表数据，如果提供了明细则先删除原有明细再重新插入</p>
     *
     * @param stockOut 出库单主表实体
     * @param details  出库单明细列表，null表示不更新明细，空列表表示清空明细
     */
    @Override
    @Transactional
    public void updateStockOut(StockOut stockOut, List<StockOutDetail> details) {
        // 更新出库单主表
        stockOutMapper.updateById(stockOut);

        // 只有当明确提供了明细数据时才更新明细（null 表示未提供，空列表表示清空）
        if (details != null) {
            // 删除原有明细
            QueryWrapper<StockOutDetail> deleteWrapper = new QueryWrapper<>();
            deleteWrapper.eq("out_id", stockOut.getOutId());
            stockOutDetailMapper.delete(deleteWrapper);

            // 重新插入明细
            if (!details.isEmpty()) {
                for (StockOutDetail detail : details) {
                    detail.setOutId(stockOut.getOutId());
                    stockOutDetailMapper.insert(detail);
                }
            }
        }
        // 如果 details 为 null，不处理明细，保持原样
    }

    /**
     * 部分更新出库单（仅更新非null字段）
     * <p>使用UpdateWrapper实现动态字段更新，避免将null值覆盖已有数据</p>
     *
     * @param stockOut 出库单实体，仅非null字段会被更新
     */
    @Override
    @Transactional
    public void partialUpdateStockOut(StockOut stockOut) {
        // 更新前先加载数据库记录，用于判断原状态并获取 relatedOrder 等完整字段
        StockOut dbStockOut = baseMapper.selectById(stockOut.getOutId());
        if (dbStockOut == null) {
            throw new RuntimeException("出库单不存在或未被更新");
        }
        // 开启"必须PDA扫码出库"时，禁止网页端把出库单状态直接改为"已出库"（须走PDA扫码确认）
        if (systemConfigService != null && systemConfigService.isPdaScanRequiredOutbound()
                && "已出库".equals(stockOut.getOutStatus())
                && !"已出库".equals(dbStockOut.getOutStatus())) {
            throw new RuntimeException("当前已开启必须PDA扫码出库，请在PDA端逐条扫码并签名确认出库");
        }

        // 构建 UpdateWrapper，只更新非 null 字段
        UpdateWrapper<StockOut> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("out_id", stockOut.getOutId());
        
        // 动态添加 SET 子句
        if (stockOut.getOutCode() != null) {
            updateWrapper.set("out_code", stockOut.getOutCode());
        }
        if (stockOut.getOutType() != null) {
            updateWrapper.set("out_type", stockOut.getOutType());
        }
        if (stockOut.getProdUnitId() != null) {
            updateWrapper.set("prod_unit_id", stockOut.getProdUnitId());
        }
        if (stockOut.getCustomerId() != null) {
            updateWrapper.set("customer_id", stockOut.getCustomerId());
        }
        if (stockOut.getRelatedOrder() != null) {
            updateWrapper.set("related_order", stockOut.getRelatedOrder());
        }
        if (stockOut.getOutDate() != null) {
            updateWrapper.set("out_date", stockOut.getOutDate());
        }
        if (stockOut.getTotalAmount() != null) {
            updateWrapper.set("total_amount", stockOut.getTotalAmount());
        }
        if (stockOut.getOutStatus() != null) {
            updateWrapper.set("out_status", stockOut.getOutStatus());
        }
        if (stockOut.getRemark() != null) {
            updateWrapper.set("remark", stockOut.getRemark());
        }
        if (stockOut.getUpdatedBy() != null) {
            updateWrapper.set("updated_by", stockOut.getUpdatedBy());
        }
        
        // 执行更新
        int rows = baseMapper.update(null, updateWrapper);
        if (rows == 0) {
            throw new RuntimeException("出库单不存在或未被更新");
        }

        // 库存与状态联动：状态由非"已出库"变为"已出库"时，扣减库存并回写台账/生产计划
        boolean statusChangedToOut = "已出库".equals(stockOut.getOutStatus())
                && !"已出库".equals(dbStockOut.getOutStatus());
        if (statusChangedToOut) {
            // 加载出库明细（须携带 stockId 才能扣减对应库存批次）
            List<StockOutDetail> details = getStockOutDetailsByStockOutId(stockOut.getOutId());
            if (details.isEmpty()) {
                throw new RuntimeException("出库单没有明细，无法出库");
            }
            // 用数据库中的完整主表信息执行库存扣减（applyOutbound 会校验库存充足并写流水，不足时抛异常整体回滚）
            stockService.applyOutbound(dbStockOut, details);
            // 出库确认后回写关联生产计划的出库时间并刷新状态
            syncPlanOutboundTime(dbStockOut);
            // 联动：回写关联成品出库台账状态为"已出库"，并回填出库批号
            syncSalesOrderStatus(dbStockOut, "已出库", details);
        }
    }

    /**
     * 删除出库单（含明细）
     * <p>先删除关联的出库明细，再删除出库单主表</p>
     *
     * @param stockOutId 出库单ID
     */
    @Override
    @Transactional
    public void deleteStockOut(Long stockOutId) {
        // 删除明细表
        QueryWrapper<StockOutDetail> detailWrapper = new QueryWrapper<>();
        detailWrapper.eq("out_id", stockOutId);
        stockOutDetailMapper.delete(detailWrapper);

        // 删除主表
        stockOutMapper.deleteById(stockOutId);
    }

    /**
     * 确认出库：草稿 → 已出库
     * <p>校验出库单为草稿状态且有明细，随后调用公共库存服务扣减库存并写入库存流水</p>
     *
     * @param stockOutId 出库单ID
     */
    @Override
    @Transactional
    public void confirmStockOut(Long stockOutId) {
        StockOut stockOut = stockOutMapper.selectById(stockOutId);
        if (stockOut == null) {
            throw new RuntimeException("出库单不存在");
        }
        if (!"草稿".equals(stockOut.getOutStatus())) {
            throw new RuntimeException("仅草稿状态的出库单可确认");
        }
        List<StockOutDetail> details = getStockOutDetailsByStockOutId(stockOutId);
        if (details.isEmpty()) {
            throw new RuntimeException("出库单没有明细，无法确认");
        }
        // 库存联动：扣减库存批次并写流水
        stockService.applyOutbound(stockOut, details);
        // 更新出库单状态为已出库
        stockOut.setOutStatus("已出库");
        stockOutMapper.updateById(stockOut);
        // 出库确认后回写关联生产计划的出库时间并刷新状态
        syncPlanOutboundTime(stockOut);
        // 联动：回写关联成品出库台账状态为"已出库"，并回填出库批号
        syncSalesOrderStatus(stockOut, "已出库", details);
    }

    /**
     * 取消出库：已出库 → 已取消
     * <p>校验出库单为已出库状态，随后回滚库存（恢复对应库存批次）并写入调整流水</p>
     *
     * @param stockOutId 出库单ID
     */
    @Override
    @Transactional
    public void cancelStockOut(Long stockOutId) {
        StockOut stockOut = stockOutMapper.selectById(stockOutId);
        if (stockOut == null) {
            throw new RuntimeException("出库单不存在");
        }
        if (!"已出库".equals(stockOut.getOutStatus())) {
            throw new RuntimeException("仅已出库状态的出库单可取消");
        }
        List<StockOutDetail> details = getStockOutDetailsByStockOutId(stockOutId);
        if (details.isEmpty()) {
            throw new RuntimeException("出库单没有明细，无法取消");
        }
        // 库存回滚：恢复库存批次并写调整流水
        stockService.rollbackOutbound(stockOut, details);
        // 更新出库单状态为已取消
        stockOut.setOutStatus("已取消");
        stockOutMapper.updateById(stockOut);
        // 联动：成品出库取消后将台账状态回退为"已开单"，避免已取消数量仍计入成品月均出库量
        syncSalesOrderStatus(stockOut, "已开单", null);
    }

    /**
     * 出库确认后回写关联生产计划的出库时间并刷新状态
     * <p>
     * 按出库单携带的计划ID（plan_id）或计划编号（plan_number）定位生产计划，
     * 出库时间取计划已有值与当前出库单出库日期中较晚的一个（只填不倒退），随后刷新计划状态。
     * 出库单未关联生产计划时不做任何处理
     * </p>
     *
     * @param stockOut 已确认出库的出库单
     */
    private void syncPlanOutboundTime(StockOut stockOut) {
        if (stockOut == null
                || (stockOut.getPlanId() == null && !StringUtils.hasText(stockOut.getPlanNumber()))) {
            return;
        }
        ProductionPlan plan;
        if (stockOut.getPlanId() != null) {
            plan = productionPlanMapper.selectById(stockOut.getPlanId());
        } else {
            plan = productionPlanMapper.selectOne(new QueryWrapper<ProductionPlan>()
                    .eq("plan_number", stockOut.getPlanNumber()));
        }
        if (plan == null) {
            return;
        }
        // 出库时间取最晚值（幂等，不倒退已有时间）
        LocalDateTime outDate = stockOut.getOutDate();
        if (outDate != null
                && (plan.getOutboundTime() == null || outDate.isAfter(plan.getOutboundTime()))) {
            plan.setOutboundTime(outDate);
            plan.setUpdatedTime(LocalDateTime.now());
            productionPlanMapper.updateById(plan);
        }
        // 刷新生产计划状态（工单均已完成时计划自动变为已完成）
        productionPlanService.refreshPlanStatus(plan.getId());
    }

    /**
     * 联动回写成品出库台账状态（不含明细批号）
     * <p>
     * 出库单确认出库时，通过 relatedOrder（台账单号）定位对应的成品出库台账，
     * 将台账状态更新为目标状态（如"已出库"），实现台账与出库单的状态同步
     * </p>
     *
     * @param stockOut     已确认的出库单（需携带 relatedOrder 字段）
     * @param targetStatus 目标状态（如"已出库"）
     */
    private void syncSalesOrderStatus(StockOut stockOut, String targetStatus) {
        syncSalesOrderStatus(stockOut, targetStatus, null);
    }

    /**
     * 联动回写成品出库台账状态与出库批号
     * <p>
     * 出库单确认出库时，通过 relatedOrder（台账单号）定位对应的成品出库台账，
     * 更新台账状态；当目标状态为"已出库"且携带出库明细时，将明细批号（含库存批次兜底）
     * 回写到台账 batch_number 字段
     * </p>
     *
     * @param stockOut     已确认的出库单（需携带 relatedOrder 字段）
     * @param targetStatus 目标状态（如"已出库"）
     * @param details      出库明细列表（用于回填批号，可为null）
     */
    private void syncSalesOrderStatus(StockOut stockOut, String targetStatus, List<StockOutDetail> details) {
        if (stockOut == null || !StringUtils.hasText(stockOut.getRelatedOrder())) {
            return;
        }
        QueryWrapper<SalesOrder> wrapper = new QueryWrapper<>();
        wrapper.eq("sales_order_code", stockOut.getRelatedOrder());
        SalesOrder salesOrder = salesOrderMapper.selectOne(wrapper);
        if (salesOrder == null) {
            return;
        }

        boolean changed = false;
        // 状态同步
        if (!targetStatus.equals(salesOrder.getStatus())) {
            salesOrder.setStatus(targetStatus);
            changed = true;
        }

        // 批号回写：确认出库后将出库明细批号回填到台账
        if ("已出库".equals(targetStatus) && details != null && !details.isEmpty()) {
            String batchNumber = resolveOutboundBatchNumber(details);
            if (StringUtils.hasText(batchNumber) && !batchNumber.equals(salesOrder.getBatchNumber())) {
                salesOrder.setBatchNumber(batchNumber);
                changed = true;
            }
        }

        if (changed) {
            salesOrderMapper.updateById(salesOrder);
        }
    }

    /**
     * 汇总出库明细批号（用于回写台账）
     * <p>
     * 优先取明细上的 batch_number；为空时按 stockId 从库存批次兜底取批号。
     * 多个不同批号以英文逗号拼接，重复批号去重
     * </p>
     *
     * @param details 出库明细列表
     * @return 汇总后的批号字符串，无可用批号时返回null
     */
    private String resolveOutboundBatchNumber(List<StockOutDetail> details) {
        List<String> batches = new java.util.ArrayList<>();
        for (StockOutDetail detail : details) {
            String batch = detail.getBatchNumber();
            // 明细未填批号时，按库存批次兜底
            if (!StringUtils.hasText(batch) && detail.getStockId() != null) {
                Stock stock = stockMapper.selectById(detail.getStockId());
                if (stock != null) {
                    batch = stock.getBatchNumber();
                }
            }
            if (StringUtils.hasText(batch) && !batches.contains(batch)) {
                batches.add(batch);
            }
        }
        if (batches.isEmpty()) {
            return null;
        }
        return String.join(",", batches);
    }

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据出库单号查询出库单
     *
     * @param stockOutCode 出库单号
     * @return 出库单实体，不存在则返回null
     */
    @Override
    public StockOut getStockOutByCode(String stockOutCode) {
        QueryWrapper<StockOut> wrapper = new QueryWrapper<>();
        wrapper.eq("out_code", stockOutCode);
        return stockOutMapper.selectOne(wrapper);
    }

    /**
     * 查询所有出库单
     *
     * @return 出库单集合
     */
    @Override
    public List<StockOut> getAllStockOuts() {
        return stockOutMapper.selectList(null);
    }

    /**
     * 根据ID查询出库单
     *
     * @param stockOutId 出库单ID
     * @return 出库单实体，不存在则返回null
     */
    @Override
    public StockOut getStockOutById(Long stockOutId) {
        return stockOutMapper.selectById(stockOutId);
    }

    /**
     * 根据出库单ID查询所有出库明细
     *
     * @param stockOutId 出库单ID
     * @return 该出库单下所有明细的集合
     */
    @Override
    public List<StockOutDetail> getStockOutDetailsByStockOutId(Long stockOutId) {
        QueryWrapper<StockOutDetail> wrapper = new QueryWrapper<>();
        wrapper.eq("out_id", stockOutId);
        return stockOutDetailMapper.selectList(wrapper);
    }

    /**
     * 新增单条出库明细
     *
     * @param detail 出库明细实体
     */
    @Override
    public void addStockOutDetail(StockOutDetail detail) {
        stockOutDetailMapper.insert(detail);
    }

    /**
     * 批量新增出库明细
     *
     * @param details 出库明细列表
     */
    @Override
    public void addStockOutDetails(List<StockOutDetail> details) {
        for (StockOutDetail detail : details) {
            stockOutDetailMapper.insert(detail);
        }
    }

    /**
     * 更新出库明细
     *
     * @param detail 出库明细实体
     */
    @Override
    public void updateStockOutDetail(StockOutDetail detail) {
        stockOutDetailMapper.updateById(detail);
    }

    /**
     * 删除出库明细
     *
     * @param detailId 出库明细ID
     */
    @Override
    public void deleteStockOutDetail(Long detailId) {
        stockOutDetailMapper.deleteById(detailId);
    }

    // endregion

    // region 单号生成
    // ===================================
    // 单号生成
    // ===================================

    /**
     * 生成出库单号
     *
     * @return 自动生成的唯一出库单号
     */
    @Override
    public String generateStockOutCode() {
        // 调用序列号生成服务获取出库单号
        return sequenceService.generateStockOutCode();
    }

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询出库单（支持多条件组合查询和时间范围筛选）
     *
     * @param stockOut           查询条件实体
     * @param keyword            关键字（模糊匹配出库单号、生产计划编号、生产计划名称，可空）
     * @param createdTimeStart   创建时间起始值（含）
     * @param createdTimeEnd     创建时间结束值（含）
     * @param updatedTimeStart   更新时间起始值（含）
     * @param updatedTimeEnd     更新时间结束值（含）
     * @param startDate          出库日期起始值（含）
     * @param endDate            出库日期结束值（含）
     * @param pageIndex          页码，从0开始
     * @param pageSize           每页数量
     * @return 出库单分页结果
     */
    @Override
    public Page<StockOut> queryStockOuts(StockOut stockOut, String keyword, LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd, LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd, LocalDate startDate, LocalDate endDate, int pageIndex, int pageSize) {
        // 将页码从0开始转换为1开始
        int actualPageIndex = pageIndex + 1;

        Page<StockOut> page = new Page<>(actualPageIndex, pageSize);
        QueryWrapper<StockOut> wrapper = new QueryWrapper<>();

        // 关键字查询：匹配出库单号、生产计划编号、生产计划名称（生产计划名称经 production_plan 子查询关联）
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like("out_code", keyword)
                    .or().like("plan_number", keyword)
                    .or().apply("EXISTS (SELECT 1 FROM production_plan pp WHERE pp.plan_number = stock_out.plan_number "
                            + "AND pp.plan_name LIKE {0} AND pp.is_deleted = 0)", "%" + keyword + "%"));
        }

        if (stockOut.getOutId() != null) {
            wrapper.eq("out_id", stockOut.getOutId());
        }
        if (StringUtils.hasText(stockOut.getOutCode())) {
            wrapper.like("out_code", stockOut.getOutCode());
        }
        if (stockOut.getProdUnitId() != null) {
            wrapper.eq("prod_unit_id", stockOut.getProdUnitId());
        }
        if (stockOut.getCustomerId() != null) {
            wrapper.eq("customer_id", stockOut.getCustomerId());
        }
        if (StringUtils.hasText(stockOut.getRelatedOrder())) {
            wrapper.like("related_order", stockOut.getRelatedOrder());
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
        if (stockOut.getCreatedBy() != null) {
            wrapper.eq("created_by", stockOut.getCreatedBy());
        }
        if (stockOut.getUpdatedBy() != null) {
            wrapper.eq("updated_by", stockOut.getUpdatedBy());
        }
        // 出库类型查询
        if (stockOut.getOutType() != null) {
            wrapper.eq("out_type", stockOut.getOutType());
        }
        // 出库状态查询
        if (StringUtils.hasText(stockOut.getOutStatus())) {
            wrapper.eq("out_status", stockOut.getOutStatus());
        }
        // 出库日期范围查询（按整天含端点：起始00:00:00，结束23:59:59）
        if (startDate != null) {
            wrapper.ge("out_date", startDate.atStartOfDay());
        }
        if (endDate != null) {
            wrapper.le("out_date", endDate.atTime(23, 59, 59));
        }

        // 按编号倒序排列
        wrapper.orderByDesc("out_code");

        Page<StockOut> result = stockOutMapper.selectPage(page, wrapper);

        // 批量解析操作人姓名（按创建人/更新人ID关联用户表）
        List<StockOut> records = result.getRecords();
        if (!records.isEmpty()) {
            Map<Long, com.tonghui.erp.Data.Entity.User> userMap = loadUserMap(records);
            records.forEach(r -> {
                if (r.getCreatedBy() != null) {
                    com.tonghui.erp.Data.Entity.User creator = userMap.get(r.getCreatedBy());
                    r.setCreatedByName(creator != null
                            ? (StringUtils.hasText(creator.getUserName()) ? creator.getUserName() : creator.getUserAccount())
                            : null);
                }
                if (r.getUpdatedBy() != null) {
                    com.tonghui.erp.Data.Entity.User updater = userMap.get(r.getUpdatedBy());
                    r.setUpdatedByName(updater != null
                            ? (StringUtils.hasText(updater.getUserName()) ? updater.getUserName() : updater.getUserAccount())
                            : null);
                }
            });
        }

        // 批量解析关联制剂名称（通过 plan_number 关联 production_plan）
        if (!records.isEmpty()) {
            Map<String, String> preparationNameMap = loadPreparationNameMapByPlanNumber(records);
            records.forEach(r -> {
                if (StringUtils.hasText(r.getPlanNumber())) {
                    r.setPreparationName(preparationNameMap.get(r.getPlanNumber()));
                }
            });

            // 兜底：成品出库类型的出库单无 planNumber，通过 relatedOrder 关联 sales_order.preparation_name 回填
            List<StockOut> unmatchedRecords = records.stream()
                    .filter(r -> !StringUtils.hasText(r.getPreparationName()) && StringUtils.hasText(r.getRelatedOrder()))
                    .collect(Collectors.toList());
            if (!unmatchedRecords.isEmpty()) {
                Map<String, String> salesOrderNameMap = loadPreparationNameMapByRelatedOrder(unmatchedRecords);
                unmatchedRecords.forEach(r -> {
                    String name = salesOrderNameMap.get(r.getRelatedOrder());
                    if (name != null) {
                        r.setPreparationName(name);
                    }
                });
            }
        }

        return result;
    }

    /**
     * 批量加载操作人/更新人用户映射（按用户ID索引）
     *
     * @param records 出库单列表
     * @return 用户ID到用户实体的映射，无数据时返回空映射
     */
    private Map<Long, com.tonghui.erp.Data.Entity.User> loadUserMap(List<StockOut> records) {
        List<Long> userIds = records.stream()
                .flatMap(r -> java.util.stream.Stream.of(r.getCreatedBy(), r.getUpdatedBy()))
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(com.tonghui.erp.Data.Entity.User::getUserId, u -> u, (a, b) -> a));
    }

    /**
     * 批量加载关联制剂名称映射（通过出库单 plan_number 关联生产计划）
     *
     * @param records 出库单列表
     * @return 生产计划编号到制剂名称的映射，无数据时返回空映射
     */
    private Map<String, String> loadPreparationNameMapByPlanNumber(List<StockOut> records) {
        List<String> planNumbers = records.stream()
                .map(StockOut::getPlanNumber)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (planNumbers.isEmpty()) {
            return Map.of();
        }
        QueryWrapper<ProductionPlan> wrapper = new QueryWrapper<>();
        wrapper.in("plan_number", planNumbers);
        wrapper.select("plan_number", "preparation_name");
        return productionPlanMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(
                        ProductionPlan::getPlanNumber,
                        p -> p.getPreparationName() != null ? p.getPreparationName() : "",
                        (a, b) -> a));
    }

    /**
     * 批量加载关联制剂名称映射（通过出库单 related_order 关联成品出库台账）
     * <p>
     * 用于成品出库类型：出库单无 plan_number，通过 relatedOrder → sales_order.sales_order_code
     * 关联回填 preparation_name
     * </p>
     *
     * @param records 出库单列表
     * @return 台账单号到制剂名称的映射，无数据时返回空映射
     */
    private Map<String, String> loadPreparationNameMapByRelatedOrder(List<StockOut> records) {
        List<String> relatedOrders = records.stream()
                .map(StockOut::getRelatedOrder)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (relatedOrders.isEmpty()) {
            return Map.of();
        }
        QueryWrapper<SalesOrder> wrapper = new QueryWrapper<>();
        wrapper.in("sales_order_code", relatedOrders);
        wrapper.select("sales_order_code", "preparation_name");
        return salesOrderMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(
                        SalesOrder::getSalesOrderCode,
                        s -> s.getPreparationName() != null ? s.getPreparationName() : "",
                        (a, b) -> a));
    }

    // endregion

    // region 带子表关联查询
    // ===================================
    // 带子表关联查询
    // ===================================

    /**
     * 查询出库单列表并关联出库明细信息
     * <p>先分页查询出库单主表数据，再批量查询关联的出库明细</p>
     *
     * @param stockOut           查询条件实体
     * @param keyword            关键字（模糊匹配出库单号、生产计划编号、生产计划名称，可空）
     * @param createdTimeStart   创建时间起始值（含）
     * @param createdTimeEnd     创建时间结束值（含）
     * @param updatedTimeStart   更新时间起始值（含）
     * @param updatedTimeEnd     更新时间结束值（含）
     * @param startDate          出库日期起始值（含）
     * @param endDate            出库日期结束值（含）
     * @param pageNum            页码，从0开始
     * @param pageSize           每页数量
     * @return 带子表关联数据的出库单分页结果
     */
    @Override
    public PagedResult<StockOutWithDetailsDto> searchWithDetails(StockOut stockOut, String keyword, LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd, LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd, LocalDate startDate, LocalDate endDate, int pageNum, int pageSize) {
        // 查询出库单主表分页数据
        Page<StockOut> parentPage = queryStockOuts(stockOut, keyword, createdTimeStart, createdTimeEnd, updatedTimeStart, updatedTimeEnd, startDate, endDate, pageNum, pageSize);
        List<StockOut> parents = parentPage.getRecords();

        PagedResult<StockOutWithDetailsDto> result = new PagedResult<>();
        if (parents.isEmpty()) {
            result.setItems(List.of());
            result.setTotalCount(parentPage.getTotal());
            result.setPageIndex(pageNum);
            result.setPageSize(pageSize);
            return result;
        }

        // 批量查询关联的出库明细
        List<Long> parentIds = parents.stream().map(StockOut::getOutId).collect(Collectors.toList());
        QueryWrapper<StockOutDetail> wrapper = new QueryWrapper<>();
        wrapper.in("out_id", parentIds);
        List<StockOutDetail> allDetails = stockOutDetailMapper.selectList(wrapper);
        Map<Long, List<StockOutDetail>> detailsMap = allDetails.stream()
                .collect(Collectors.groupingBy(StockOutDetail::getOutId));

        // 批量解析明细仓库名称（按生产单位ID关联 production_unit 表）
        fillDetailWarehouseNames(allDetails);

        // 批量解析明细库存标识（物料编码_入库单号）
        fillDetailInventoryKeys(allDetails);

        // 组装带子表数据的DTO
        List<StockOutWithDetailsDto> dtos = parents.stream().map(parent -> {
            StockOutWithDetailsDto dto = new StockOutWithDetailsDto();
            BeanUtils.copyProperties(parent, dto);
            dto.setDetails(detailsMap.getOrDefault(parent.getOutId(), List.of()));
            return dto;
        }).collect(Collectors.toList());

        result.setItems(dtos);
        result.setTotalCount(parentPage.getTotal());
        result.setPageIndex(pageNum);
        result.setPageSize(pageSize);
        return result;
    }

    // endregion

    // region 批量出库（按制剂处方）
    // ===================================
    // 批量出库（按制剂处方）
    // ===================================

    /**
     * 按生产计划获取批量出库处方明细
     * <p>
     * 根据生产计划关联的制剂，取制剂处方明细，计算每个物料应出数量（处方量×生产倍数），
     * 并匹配合格的可用库存批次（FIFO排序）
     * </p>
     *
     * @param planCode   生产计划编号
     * @param multiplier 生产倍数（可为空，默认1倍）
     * @return 处方明细列表（含可用库存批次）
     */
    @Override
    public List<PlanDetailItemDto> getPlanDetail(String planCode, BigDecimal multiplier) {
        if (!StringUtils.hasText(planCode)) {
            throw new RuntimeException("生产计划编号不能为空");
        }

        // 查询生产计划，获取关联制剂
        QueryWrapper<ProductionPlan> planWrapper = new QueryWrapper<>();
        planWrapper.eq("plan_number", planCode);
        ProductionPlan plan = productionPlanMapper.selectOne(planWrapper);
        if (plan == null) {
            throw new RuntimeException("生产计划不存在: " + planCode);
        }

        // 按制剂ID组装处方明细与可用库存批次
        return buildPreparationDetailItems(plan.getPreparationId(), multiplier);
    }

    /**
     * 根据制剂ID获取批量出库处方明细
     * <p>
     * 按制剂ID取制剂处方明细，计算每个物料应出数量（处方量×生产倍数），
     * 并匹配合格的可用库存批次（FIFO排序），批次携带单价与金额（应出数量×单价）
     * </p>
     *
     * @param preparationId 制剂ID（必填）
     * @param multiplier    生产倍数（可为空，默认1倍）
     * @return 处方明细列表（含序号、可用库存批次、单价、金额、库存状态）
     */
    @Override
    public List<PlanDetailItemDto> getPreparationDetail(Long preparationId, BigDecimal multiplier) {
        if (preparationId == null) {
            throw new RuntimeException("制剂ID不能为空");
        }
        return buildPreparationDetailItems(preparationId, multiplier);
    }

    /**
     * 组装制剂处方明细与可用库存批次（按制剂ID）
     * <p>
     * 查询制剂处方明细，计算每个物料应出数量（处方量×生产倍数），
     * 并匹配合格的可用库存批次（FIFO排序），批次携带单价与金额（应出数量×单价），
     * 同时为每个物料填充序号（从1开始）与制剂名称
     * </p>
     *
     * @param preparationId 制剂ID
     * @param multiplier    生产倍数（可为空，默认1倍）
     * @return 处方明细列表
     */
    private List<PlanDetailItemDto> buildPreparationDetailItems(Long preparationId, BigDecimal multiplier) {
        BigDecimal times = multiplier != null ? multiplier : BigDecimal.ONE;

        // 查询制剂信息（取制剂名称，查不到时置空，不阻断处方明细返回）
        Preparation preparation = preparationMapper.selectById(preparationId);
        String preparationName = preparation != null ? preparation.getPreparationName() : null;

        // 查询制剂处方明细
        QueryWrapper<PreparationFormula> formulaWrapper = new QueryWrapper<>();
        formulaWrapper.eq("preparation_id", preparationId);
        List<PreparationFormula> formulas = preparationFormulaMapper.selectList(formulaWrapper);
        if (formulas == null || formulas.isEmpty()) {
            throw new RuntimeException("该制剂没有处方明细: " + preparationId);
        }

        // 组装处方明细与可用库存批次（带序号与金额）
        List<PlanDetailItemDto> items = new ArrayList<>();
        int index = 1;
        for (PreparationFormula formula : formulas) {
            PlanDetailItemDto item = new PlanDetailItemDto();
            item.setIndex(index++);
            item.setPreparationName(preparationName);
            item.setMaterialCode(formula.getMaterialCode());
            item.setMaterialName(formula.getMaterialName());
            item.setMaterialCategory(formula.getMaterialCategory());
            item.setUnitName(formula.getUnitName());
            item.setDosage(formula.getDosage());
            BigDecimal requiredQty = formula.getDosage() != null
                    ? formula.getDosage().multiply(times) : BigDecimal.ZERO;
            item.setRequiredQty(requiredQty);
            item.setAvailableBatches(findAvailableBatches(formula.getMaterialCode(), requiredQty));
            items.add(item);
        }
        return items;
    }

    /**
     * 批量出库确认：一次事务内创建出库单并确认生效
     * <p>
     * 创建出库单（自动生成单号）及明细，随后扣减对应库存批次并写入库存流水，
     * 库存不足时整体回滚
     * </p>
     *
     * @param request 批量出库请求（出库类型、关联单号、仓库、明细列表）
     * @return 已确认的出库单
     */
    @Override
    @Transactional
    public StockOut batchConfirm(BatchOutboundRequest request) {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new RuntimeException("出库明细不能为空");
        }
        if (!StringUtils.hasText(request.getOutType())) {
            throw new RuntimeException("出库类型不能为空");
        }

        // 创建出库单（草稿状态）
        StockOut stockOut = new StockOut();
        stockOut.setOutCode(sequenceService.generateStockOutCode());
        stockOut.setOutType(request.getOutType());
        stockOut.setProdUnitId(request.getProdUnitId());
        stockOut.setRelatedOrder(request.getRelatedOrder());
        stockOut.setOutDate(LocalDateTime.now());
        stockOut.setOutStatus("草稿");
        stockOut.setRemark(request.getRemark());
        stockOutMapper.insert(stockOut);

        // 保存出库明细
        List<StockOutDetail> details = new ArrayList<>();
        for (BatchOutboundItemDto item : request.getItems()) {
            if (item.getQuantity() == null || item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new RuntimeException("出库数量必须大于0: " + item.getItemName());
            }
            StockOutDetail detail = new StockOutDetail();
            detail.setOutId(stockOut.getOutId());
            detail.setStockId(item.getStockId());
            detail.setItemCode(item.getItemCode());
            detail.setItemName(item.getItemName());
            detail.setCategoryName(item.getCategoryName());
            detail.setUnitName(item.getUnitName());
            detail.setBatchNumber(item.getBatchNumber());
            detail.setQuantity(item.getQuantity());
            detail.setUnitPrice(item.getUnitPrice());
            detail.setAmount(item.getQuantity() != null && item.getUnitPrice() != null
                    ? item.getQuantity().multiply(item.getUnitPrice()) : null);
            // 自动填充来源入库单号与明细级出库仓库
            if (item.getStockId() != null) {
                Stock stock = stockMapper.selectById(item.getStockId());
                if (stock != null) {
                    detail.setProdUnitId(stock.getProdUnitId());
                    // 物品类型以库存批次为准（成品为 preparation）
                    detail.setItemType(resolveItemType(stock, detail));
                    if (stock.getStockInId() != null) {
                        StockIn stockIn = stockInMapper.selectById(stock.getStockInId());
                        if (stockIn != null) {
                            detail.setRelatedInCode(stockIn.getInCode());
                        }
                    }
                }
            }
            stockOutDetailMapper.insert(detail);
            details.add(detail);
        }

        // 库存联动：扣减库存批次并写流水（库存不足抛异常整体回滚）
        stockService.applyOutbound(stockOut, details);

        // 更新出库单状态为已出库
        stockOut.setOutStatus("已出库");
        stockOutMapper.updateById(stockOut);
// 出库确认后回写关联生产计划的出库时间并刷新状态
        syncPlanOutboundTime(stockOut);
        // 状态同步：回写关联成品出库台账状态为"已出库"，并回填出库批号
        syncSalesOrderStatus(stockOut, "已出库", details);
        return stockOut;
    }

    /**
     * 查询某物料的合格可用库存批次（FIFO排序，按入库时间升序）
     *
     * @param materialCode 物料编码
     * @param requiredQty  应出数量（用于计算批次金额：应出数量×单价）
     * @return 可用库存批次列表（含单价与金额）
     */
    private List<AvailableBatchDto> findAvailableBatches(String materialCode, BigDecimal requiredQty) {
        QueryWrapper<Stock> wrapper = new QueryWrapper<>();
        wrapper.eq("item_code", materialCode);
        wrapper.eq("stock_status", "合格");
        wrapper.gt("quantity", 0);
        wrapper.orderByAsc("created_time");
        List<Stock> stocks = stockMapper.selectList(wrapper);

        // 仓库名称映射（一次性查询生产单位表）
        List<Long> unitIds = stocks.stream()
                .map(Stock::getProdUnitId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, String> unitNames = unitIds.isEmpty() ? Map.of() :
                productionUnitMapper.selectList(new QueryWrapper<ProductionUnit>().in("prod_unit_id", unitIds))
                        .stream()
                        .collect(Collectors.toMap(ProductionUnit::getProdUnitId,
                                ProductionUnit::getProdUnitName, (a, b) -> a));

        // 来源入库单号映射（一次性查询入库单表）
        List<Long> stockInIds = stocks.stream()
                .map(Stock::getStockInId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, String> stockInCodeMap;
        if (!stockInIds.isEmpty()) {
            QueryWrapper<StockIn> siWrapper = new QueryWrapper<>();
            siWrapper.in("in_id", stockInIds);
            siWrapper.select("in_id", "in_code");
            stockInCodeMap = stockInMapper.selectList(siWrapper).stream()
                    .filter(si -> si.getInId() != null && StringUtils.hasText(si.getInCode()))
                    .collect(Collectors.toMap(StockIn::getInId, StockIn::getInCode, (a, b) -> a));
        } else {
            stockInCodeMap = new java.util.HashMap<>();
        }

        return stocks.stream().map(s -> {
            AvailableBatchDto batch = new AvailableBatchDto();
            batch.setStockId(s.getStockId());
            batch.setItemCode(s.getItemCode());
            batch.setItemName(s.getItemName());
            batch.setCategoryName(s.getCategoryName());
            batch.setUnitName(s.getUnitName());
            batch.setBatchNumber(s.getBatchNumber());
            batch.setExpiryDate(s.getExpiryDate());
            batch.setProdUnitId(s.getProdUnitId());
            batch.setWarehouseName(unitNames.getOrDefault(s.getProdUnitId(), ""));
            batch.setQuantity(s.getQuantity());
            batch.setUnitPrice(s.getUnitPrice());
            batch.setAmount(s.getUnitPrice() != null && requiredQty != null
                    ? requiredQty.multiply(s.getUnitPrice()) : null);
            batch.setStockStatus(s.getStockStatus() != null ? String.valueOf(s.getStockStatus()) : null);
            batch.setPlanNumber(s.getPlanNumber());
            batch.setRelatedOrderCode(stockInCodeMap.get(s.getStockInId()));
            return batch;
        }).collect(Collectors.toList());
    }

    /**
     * 批量回填出库明细的仓库名称
     * <p>按明细中的生产单位ID（prodUnitId）一次性查询生产单位表并设置仓库名称</p>
     *
     * @param details 出库明细列表（可为空）
     */
    private void fillDetailWarehouseNames(List<StockOutDetail> details) {
        if (details == null || details.isEmpty()) {
            return;
        }
        List<Long> unitIds = details.stream()
                .map(StockOutDetail::getProdUnitId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        if (unitIds.isEmpty()) {
            return;
        }
        Map<Long, String> unitNames = productionUnitMapper
                .selectList(new QueryWrapper<ProductionUnit>().in("prod_unit_id", unitIds))
                .stream()
                .collect(Collectors.toMap(ProductionUnit::getProdUnitId,
                        ProductionUnit::getProdUnitName, (a, b) -> a));
        details.forEach(d -> d.setWarehouseName(unitNames.getOrDefault(d.getProdUnitId(), "")));
    }

    /**
     * 批量回填出库明细的库存标识（inventoryKey）
     * <p>格式：物料编码_入库单号（与盘点/调拨/退库统一标识格式）</p>
     * <p>通过明细中的 stockId → 库存表.stockInId → 入库单表.inCode 三级关联解析</p>
     *
     * @param details 出库明细列表（可为空）
     */
    private void fillDetailInventoryKeys(List<StockOutDetail> details) {
        if (details == null || details.isEmpty()) {
            return;
        }
        // 收集所有非空 stockId
        List<Long> stockIds = details.stream()
                .map(StockOutDetail::getStockId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        if (stockIds.isEmpty()) {
            return;
        }
        // stockId → stockInId 映射
        Map<Long, Long> stockToInIdMap = stockMapper.selectBatchIds(stockIds).stream()
                .filter(s -> s.getStockInId() != null)
                .collect(Collectors.toMap(Stock::getStockId, Stock::getStockInId, (a, b) -> a));
        // stockInId → inCode 映射
        List<Long> inIds = new ArrayList<>(new java.util.HashSet<>(stockToInIdMap.values()));
        Map<Long, String> inCodeMap = inIds.isEmpty() ? java.util.Map.of()
                : stockInMapper.selectBatchIds(inIds).stream()
                        .collect(Collectors.toMap(StockIn::getInId, StockIn::getInCode, (a, b) -> a));
        // 逐条拼接 inventoryKey = itemCode + "_" + inCode
        details.forEach(d -> {
            Long stockInId = d.getStockId() != null ? stockToInIdMap.get(d.getStockId()) : null;
            String inCode = stockInId != null ? inCodeMap.get(stockInId) : null;
            d.setInventoryKey(d.getItemCode() + "_" + (inCode != null ? inCode : ""));
        });
    }

    // endregion
}
