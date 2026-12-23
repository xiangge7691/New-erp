package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Dto.Warehouse.CheckItemRequest;
import com.tonghui.erp.Common.Dto.Warehouse.CheckOrderCreateDto;
import com.tonghui.erp.Common.Dto.Warehouse.CheckOrderDetailDto;
import com.tonghui.erp.Common.Dto.Warehouse.CheckOrderDetailItemDto;
import com.tonghui.erp.Common.Dto.Warehouse.StockDetailItemDto;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Data.Entity.CheckOrder;
import com.tonghui.erp.Data.Entity.CheckOrderDetail;
import com.tonghui.erp.Data.Entity.Material;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.mapper.CheckOrderDetailMapper;
import com.tonghui.erp.Data.mapper.CheckOrderMapper;
import com.tonghui.erp.Data.mapper.MaterialMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Service.CheckOrderService;
import com.tonghui.erp.Service.StockService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 盘点单服务实现类
 * <p>
 * 实现盘点单查询、盘点仓库/库存明细查询及提交盘点业务：
 * 提交盘点时在同事务内计算差异（实盘-系统），对有差异的库存行调整数量
 * （盘盈加正差异、盘亏加负差异），生成盘盈入库/盘亏出库流水，并保存主表与明细
 * </p>
 */
@Service
public class CheckOrderServiceImpl extends ServiceImpl<CheckOrderMapper, CheckOrder>
        implements CheckOrderService {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    @Autowired
    private CheckOrderDetailMapper checkOrderDetailMapper;

    @Autowired
    private StockMapper stockMapper;

    /** 入库单数据访问层，用于库存标识解析 */
    @Autowired
    private StockInMapper stockInMapper;

    @Autowired
    private ProductionUnitMapper productionUnitMapper;

    @Autowired
    private MaterialMapper materialMapper;

    @Autowired
    private StockService stockService;

    @Autowired
    private UserMapper userMapper;

    /** 盘点单号生成最大重试次数（处理并发编号冲突） */
    private static final int MAX_RETRY = 3;

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 分页查询盘点单列表
     *
     * @param warehouse 仓库名称筛选（可选）
     * @param keyword   搜索关键词（盘点单号/物料名称，可选）
     * @param startTime 创建时间起始（可选）
     * @param endTime   创建时间结束（可选）
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页数量
     * @return 分页结果（主表信息列表）
     */
    @Override
    public Page<CheckOrder> queryCheckOrders(String warehouse, String keyword, String startTime, String endTime, int pageIndex, int pageSize) {
        Page<CheckOrder> page = new Page<>(pageIndex + 1, pageSize);
        QueryWrapper<CheckOrder> wrapper = new QueryWrapper<>();

        if (StringUtils.hasText(warehouse)) {
            wrapper.eq("warehouse", warehouse);
        }
        // 关键词：盘点单号模糊匹配 + 明细物料名称模糊匹配
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like("check_no", keyword)
                    .or().exists("SELECT 1 FROM check_order_detail d WHERE d.check_order_id = check_order.id "
                            + "AND d.material_name LIKE CONCAT('%', {0}, '%')", keyword));
        }
        // 创建时间范围查询
        if (StringUtils.hasText(startTime)) {
            wrapper.ge("created_time", startTime);
        }
        if (StringUtils.hasText(endTime)) {
            wrapper.le("created_time", endTime);
        }
        wrapper.orderByDesc("created_time");
        return this.page(page, wrapper);
    }

    /**
     * 获取所有仓库名称列表（生产单位名称）
     *
     * @return 仓库名称列表
     */
    @Override
    public List<String> getWarehouseList() {
        List<ProductionUnit> units = productionUnitMapper.selectList(
                new QueryWrapper<ProductionUnit>().orderByAsc("prod_unit_id"));
        return units.stream().map(ProductionUnit::getProdUnitName).toList();
    }

    /**
     * 获取仓库库存明细（盘点用）
     *
     * @param warehouse 仓库名称（必填）
     * @param showZero  是否显示零库存（默认false）
     * @param keyword   搜索关键词（物料名称/批号/编码，可选）
     * @return 库存明细列表
     */
    @Override
    public List<StockDetailItemDto> getStockDetails(String warehouse, Boolean showZero, String keyword) {
        if (!StringUtils.hasText(warehouse)) {
            throw new RuntimeException("仓库不能为空");
        }
        Long prodUnitId = resolveProdUnitId(warehouse);

        QueryWrapper<Stock> wrapper = new QueryWrapper<>();
        wrapper.eq("prod_unit_id", prodUnitId);
        if (!Boolean.TRUE.equals(showZero)) {
            wrapper.gt("quantity", BigDecimal.ZERO);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like("item_name", keyword)
                    .or().like("batch_number", keyword)
                    .or().like("item_code", keyword));
        }
        wrapper.orderByAsc("item_code", "batch_number");
        List<Stock> stocks = stockMapper.selectList(wrapper);

        // 批量加载入库单号映射
        List<Long> stockInIds = stocks.stream().map(Stock::getStockInId).filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, String> inCodeMapTemp = new java.util.HashMap<>();
        if (!stockInIds.isEmpty()) {
            inCodeMapTemp = stockInMapper.selectList(new QueryWrapper<StockIn>().in("in_id", stockInIds))
                    .stream().collect(Collectors.toMap(StockIn::getInId, StockIn::getInCode, (a, b) -> a));
        }
        Map<Long, String> inCodeMap = inCodeMapTemp;

        return stocks.stream().map(stock -> {
            StockDetailItemDto dto = new StockDetailItemDto();
            dto.setStockId(stock.getStockId());
            dto.setInventoryKey(stock.getItemCode() + "_" + inCodeMap.getOrDefault(stock.getStockInId(), ""));
            dto.setMaterialCode(stock.getItemCode());
            dto.setMaterialName(stock.getItemName());
            dto.setCategory(stock.getCategoryName());
            dto.setBatchNo(stock.getBatchNumber());
            dto.setWarehouse(warehouse);
            dto.setStatus(stock.getStockStatus() != null ? String.valueOf(stock.getStockStatus()) : null);
            dto.setSystemStock(stock.getQuantity());
            dto.setUnit(stock.getUnitName());
            return dto;
        }).toList();
    }

    // endregion

    // region 提交盘点
    // ===================================
    // 提交盘点
    // ===================================

    /**
     * 提交盘点
     * <p>
     * 自动计算差异（实盘-系统）并生成盘点结果（盘盈/盘亏/盘平），
     * 对有差异的物料调整库存并生成盘点调整流水，保存盘点单主表与明细
     * </p>
     *
     * @param dto 盘点请求（仓库+明细）
     * @return 创建后的盘点单（含单号与统计结果）
     */
    @Override
    @Transactional
    public CheckOrder createCheckOrder(CheckOrderCreateDto dto) {
        // 参数校验
        if (!StringUtils.hasText(dto.getWarehouse())) {
            throw new RuntimeException("盘点仓库不能为空");
        }
        if (dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new RuntimeException("盘点数据不能为空");
        }
        Long prodUnitId = resolveProdUnitId(dto.getWarehouse());

        // 逐项校验并计算差异与统计
        List<CheckOrderDetail> details = new ArrayList<>();
        // 与 details 一一对应：手工添加且无库存行时为待新建的库存模板，否则为 null
        List<Stock> pendingNewStocks = new ArrayList<>();
        // 同一盘点单内已出现的库存批次，防止同一批次被重复盘点
        Set<Long> seenStockIds = new HashSet<>();
        // 同一盘点单内手工添加明细的 物料+批号+状态 去重键
        Set<String> seenManualKeys = new HashSet<>();
        int profitCount = 0;
        int lossCount = 0;
        int matchCount = 0;
        for (CheckItemRequest item : dto.getItems()) {
            if (item.getActualStock() == null || item.getActualStock().compareTo(BigDecimal.ZERO) < 0) {
                throw new RuntimeException("实盘数量不能为负数: " + describeItem(item));
            }

            Stock stock = null;
            Stock newStock = null;
            int manualAdd = 0;
            if (item.getStockId() != null) {
                // 指定库存批次ID（优先于库存标识，兼容无入库单的盘点盘盈库存行）
                stock = stockMapper.selectById(item.getStockId());
                if (stock == null) {
                    throw new RuntimeException("库存记录不存在: stockId=" + item.getStockId());
                }
                if (!prodUnitId.equals(stock.getProdUnitId())) {
                    throw new RuntimeException("库存记录不属于盘点仓库: " + stock.getItemName());
                }
            } else if (StringUtils.hasText(item.getInventoryKey())) {
                stock = resolveStock(item.getInventoryKey(), dto.getWarehouse(), prodUnitId);
            } else {
                // 手工添加的物料明细项（未入过库、无库存行）
                manualAdd = 1;
                if (!StringUtils.hasText(item.getItemCode())) {
                    throw new RuntimeException("库存标识与物料编码不能同时为空");
                }
                if (item.getActualStock().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new RuntimeException("手工添加明细的实盘数量必须大于0: " + item.getItemCode());
                }
                if (!StringUtils.hasText(item.getBatchNo())) {
                    throw new RuntimeException("手工添加明细的批号不能为空: " + item.getItemCode());
                }
                Material material = resolveMaterialByCode(item.getItemCode().trim());
                String batchNo = item.getBatchNo().trim();
                String stockStatus = normalizeStockStatus(item.getStockStatus());
                // 同单内手工明细按 物料+批号+状态 去重，防止重复盘盈
                String manualKey = material.getMaterialCode() + "|" + batchNo + "|" + stockStatus;
                if (!seenManualKeys.add(manualKey)) {
                    throw new RuntimeException("盘点明细重复：同一物料同批号同状态仅允许出现一次: " + describeItem(item));
                }
                // 同物料+仓库+批号+状态已存在库存行时合并盘盈，避免拆出重复批次
                List<Stock> candidates = stockMapper.selectList(new QueryWrapper<Stock>()
                        .eq("item_code", material.getMaterialCode())
                        .eq("prod_unit_id", prodUnitId)
                        .eq("batch_number", batchNo)
                        .eq("stock_status", stockStatus));
                if (candidates.size() > 1) {
                    throw new RuntimeException("存在多个同物料同批号库存批次，请从库存明细中选择: "
                            + material.getMaterialCode() + " / " + batchNo);
                } else if (candidates.size() == 1) {
                    stock = candidates.get(0);
                } else {
                    // 无库存行：记录待新建的库存模板，执行调整时落库（盘盈）
                    newStock = new Stock();
                    newStock.setProdUnitId(prodUnitId);
                    newStock.setItemType("material");
                    newStock.setItemId(material.getMaterialId());
                    newStock.setItemCode(material.getMaterialCode());
                    newStock.setItemName(material.getMaterialName());
                    newStock.setCategoryName(material.getCategoryName());
                    newStock.setUnitName(material.getUnitName());
                    newStock.setBatchNumber(batchNo);
                    newStock.setStockStatus(stockStatus);
                    newStock.setQuantity(item.getActualStock());
                }
            }

            BigDecimal systemStock;
            if (stock != null) {
                if (!seenStockIds.add(stock.getStockId())) {
                    throw new RuntimeException("盘点明细重复：同一库存批次仅允许出现一次: " + describeItem(item));
                }
                systemStock = stock.getQuantity();
            } else {
                systemStock = BigDecimal.ZERO;
            }
            BigDecimal difference = item.getActualStock().subtract(systemStock);
            int cmp = difference.compareTo(BigDecimal.ZERO);
            String result = cmp > 0 ? "盘盈" : (cmp < 0 ? "盘亏" : "盘平");
            if (cmp > 0) {
                profitCount++;
            } else if (cmp < 0) {
                lossCount++;
            } else {
                matchCount++;
            }

            CheckOrderDetail detail = new CheckOrderDetail();
            detail.setManualAdd(manualAdd);
            if (newStock != null) {
                detail.setStockId(null);
                detail.setInventoryKey(buildManualInventoryKey(newStock.getItemCode(), newStock.getBatchNumber()));
                detail.setMaterialCode(newStock.getItemCode());
                detail.setMaterialName(newStock.getItemName());
                detail.setCategory(newStock.getCategoryName());
                detail.setBatchNo(newStock.getBatchNumber());
                detail.setStatus(String.valueOf(newStock.getStockStatus()));
                detail.setUnit(newStock.getUnitName());
            } else {
                detail.setStockId(stock.getStockId());
                detail.setInventoryKey(manualAdd == 1
                        ? buildManualInventoryKey(stock.getItemCode(), StringUtils.hasText(item.getBatchNo())
                                ? item.getBatchNo().trim() : stock.getBatchNumber())
                        : (StringUtils.hasText(item.getInventoryKey())
                                ? item.getInventoryKey() : buildStockInventoryKey(stock)));
                detail.setMaterialCode(stock.getItemCode());
                detail.setMaterialName(stock.getItemName());
                detail.setCategory(stock.getCategoryName());
                detail.setBatchNo(stock.getBatchNumber());
                detail.setStatus(stock.getStockStatus() != null ? String.valueOf(stock.getStockStatus()) : "合格");
                detail.setUnit(stock.getUnitName());
            }
            detail.setWarehouse(dto.getWarehouse());
            detail.setSystemStock(systemStock);
            detail.setActualStock(item.getActualStock());
            detail.setDifference(difference);
            detail.setResult(result);
            details.add(detail);
            pendingNewStocks.add(newStock);
        }

        // 保存主表（带编号冲突重试）
        CheckOrder order = new CheckOrder();
        order.setWarehouse(dto.getWarehouse());
        order.setMaterialCount(details.size());
        order.setProfitCount(profitCount);
        order.setLossCount(lossCount);
        order.setMatchCount(matchCount);
        Long currentUserId = EntityUtils.getCurrentUserId();
        order.setOperatorId(currentUserId);
        order.setOperatorName(resolveUserName(currentUserId));

        for (int i = 0; i < MAX_RETRY; i++) {
            order.setCheckNo(generateCheckNo());
            order.setId(null);
            try {
                this.save(order);
                break;
            } catch (DuplicateKeyException e) {
                if (i == MAX_RETRY - 1) {
                    throw new RuntimeException("创建失败: 盘点单号生成冲突，请稍后重试", e);
                }
            }
        }

        // 逐项调整库存并写流水
        for (int i = 0; i < details.size(); i++) {
            applyCheckAdjustment(order.getId(), order.getCheckNo(), details.get(i), pendingNewStocks.get(i));
        }

        return order;
    }

    /**
     * 执行单条盘点库存调整并写流水
     * <p>
     * 差异不为0时调整库存数量（盘盈加正差异、盘亏加负差异），
     * 生成盘盈入库（正变动）或盘亏出库（负变动）流水；
     * 手工添加且无库存行的物料明细先新建库存行，再写盘盈入库流水
     * </p>
     *
     * @param orderId  盘点单主表ID
     * @param checkNo  盘点单号（流水关联单据号）
     * @param detail   盘点明细（含差异与结果）
     * @param newStock 手工添加且无库存行时的待新建库存模板（有库存行时为null）
     */
    private void applyCheckAdjustment(Long orderId, String checkNo, CheckOrderDetail detail, Stock newStock) {
        if (newStock != null) {
            // 手工添加的物料明细无库存行：新建库存行（盘点盘盈）
            newStock.setRemark("盘点盘盈新建");
            stockMapper.insert(newStock);
            detail.setStockId(newStock.getStockId());
            stockService.insertTransaction(newStock, "盘盈入库", "check", orderId, checkNo,
                    "盘点单: " + orderId, BigDecimal.ZERO, detail.getDifference());
        } else {
            int cmp = detail.getDifference().compareTo(BigDecimal.ZERO);
            if (cmp != 0) {
                Stock stock = stockMapper.selectById(detail.getStockId());
                if (stock == null) {
                    throw new RuntimeException("库存记录不存在: " + detail.getMaterialName());
                }
                BigDecimal before = stock.getQuantity();
                BigDecimal after = before.add(detail.getDifference());
                // 盘亏不会导致负库存（差异 >= -系统库存），兜底钳制到0
                if (after.compareTo(BigDecimal.ZERO) < 0) {
                    after = BigDecimal.ZERO;
                }
                stock.setQuantity(after);
                stockMapper.updateById(stock);

                // 写入盘点调整流水（盘盈为正变动、盘亏为负变动）
                String transactionType = cmp > 0 ? "盘盈入库" : "盘亏出库";
                stockService.insertTransaction(stock, transactionType, "check", orderId, checkNo,
                        "盘点单: " + orderId, before, detail.getDifference());
            }
        }

        // 落库明细
        detail.setCheckOrderId(orderId);
        checkOrderDetailMapper.insert(detail);
    }

    /**
     * 查询盘点单详情（含明细）
     *
     * @param id 盘点单ID
     * @return 盘点单详情（主表+明细）
     */
    @Override
    public CheckOrderDetailDto getCheckOrderDetail(Long id) {
        CheckOrder order = this.getById(id);
        if (order == null) {
            throw new RuntimeException("盘点单不存在");
        }
        List<CheckOrderDetail> details = checkOrderDetailMapper.selectList(
                new QueryWrapper<CheckOrderDetail>().eq("check_order_id", id));

        CheckOrderDetailDto dto = new CheckOrderDetailDto();
        dto.setId(order.getId());
        dto.setCheckNo(order.getCheckNo());
        dto.setWarehouse(order.getWarehouse());
        dto.setMaterialCount(order.getMaterialCount());
        dto.setProfitCount(order.getProfitCount());
        dto.setLossCount(order.getLossCount());
        dto.setMatchCount(order.getMatchCount());
        dto.setOperatorName(order.getOperatorName());
        dto.setCreatedAt(order.getCreatedTime());

        dto.setItems(details.stream().map(d -> {
            CheckOrderDetailItemDto item = new CheckOrderDetailItemDto();
            item.setMaterialCode(d.getMaterialCode());
            item.setMaterialName(d.getMaterialName());
            item.setCategory(d.getCategory());
            item.setBatchNo(d.getBatchNo());
            item.setWarehouse(d.getWarehouse());
            item.setStatus(d.getStatus());
            item.setSystemStock(d.getSystemStock());
            item.setActualStock(d.getActualStock());
            item.setDifference(d.getDifference());
            item.setResult(d.getResult());
            item.setUnit(d.getUnit());
            item.setManualAdd(d.getManualAdd());
            return item;
        }).toList());
        return dto;
    }

    // endregion

    // region 私有工具方法
    // ===================================
    // 私有工具方法
    // ===================================

    /**
     * 描述盘点请求项（用于异常提示）
     *
     * @param item 盘点请求项
     * @return 可读描述（库存标识/物料编码/库存批次ID）
     */
    private String describeItem(CheckItemRequest item) {
        if (StringUtils.hasText(item.getInventoryKey())) {
            return item.getInventoryKey();
        }
        if (StringUtils.hasText(item.getItemCode())) {
            return item.getItemCode() + (StringUtils.hasText(item.getBatchNo()) ? " / " + item.getBatchNo() : "");
        }
        return item.getStockId() != null ? "stockId=" + item.getStockId() : "未指定物料";
    }

    /**
     * 按物料编码查询物料主数据
     *
     * @param materialCode 物料编码
     * @return 物料主数据
     */
    private Material resolveMaterialByCode(String materialCode) {
        List<Material> materials = materialMapper.selectList(
                new QueryWrapper<Material>().eq("material_code", materialCode));
        if (materials.isEmpty()) {
            throw new RuntimeException("物料不存在: " + materialCode);
        }
        return materials.get(0);
    }

    /**
     * 规范化库存状态（为空默认合格，仅允许合格/待检/不合格）
     *
     * @param stockStatus 请求中的库存状态
     * @return 规范化后的库存状态
     */
    private String normalizeStockStatus(String stockStatus) {
        if (!StringUtils.hasText(stockStatus)) {
            return "合格";
        }
        String value = stockStatus.trim();
        if (!"合格".equals(value) && !"待检".equals(value) && !"不合格".equals(value)) {
            throw new RuntimeException("库存状态只能是合格/待检/不合格: " + value);
        }
        return value;
    }

    /**
     * 按库存批次反推库存标识（格式：物料编码_入库单号）
     *
     * @param stock 库存批次
     * @return 库存标识
     */
    private String buildStockInventoryKey(Stock stock) {
        String inCode = null;
        if (stock.getStockInId() != null) {
            StockIn stockIn = stockInMapper.selectById(stock.getStockInId());
            if (stockIn != null) {
                inCode = stockIn.getInCode();
            }
        }
        return stock.getItemCode() + "_" + (inCode != null ? inCode : "");
    }

    /**
     * 构建手工添加明细的库存标识（格式：MANUAL:物料编码:批号，超出列长度截断）
     *
     * @param materialCode 物料编码
     * @param batchNo      批号
     * @return 库存标识
     */
    private String buildManualInventoryKey(String materialCode, String batchNo) {
        String key = "MANUAL:" + (materialCode != null ? materialCode : "")
                + ":" + (batchNo != null ? batchNo : "");
        return key.length() <= 100 ? key : key.substring(0, 100);
    }

    /**
     * 生成盘点单号（PD-YYYYMMDD-NNN）
     * <p>查询最大单号时绕过软删除过滤，避免与已软删除单号冲突</p>
     *
     * @return 盘点单号
     */
    private String generateCheckNo() {
        String prefix = "PD-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String lastNo = baseMapper.selectMaxCheckNoByPrefix(prefix);
        int sequence = 1;
        if (StringUtils.hasText(lastNo) && lastNo.length() > prefix.length()) {
            try {
                sequence = Integer.parseInt(lastNo.substring(prefix.length())) + 1;
            } catch (Exception e) {
                sequence = 1;
            }
        }
        return prefix + String.format("%03d", sequence);
    }

    /**
     * 根据仓库名称解析生产单位ID
     *
     * @param warehouse 仓库名称
     * @return 生产单位ID
     */
    private Long resolveProdUnitId(String warehouse) {
        List<ProductionUnit> units = productionUnitMapper.selectList(
                new QueryWrapper<ProductionUnit>().eq("prod_unit_name", warehouse));
        if (units.isEmpty()) {
            throw new RuntimeException("仓库不存在: " + warehouse);
        }
        return units.get(0).getProdUnitId();
    }

    /**
     * 根据库存标识反查库存记录
     * <p>
     * 库存标识格式：物料编码_入库单号，通过入库单号精确定位库存行
     * </p>
     *
     * @param inventoryKey 库存标识
     * @param warehouse    仓库名称
     * @param prodUnitId   生产单位ID
     * @return 库存记录
     */
    private Stock resolveStock(String inventoryKey, String warehouse, Long prodUnitId) {
        String[] parts = parseInventoryKey(inventoryKey);
        String itemCode = parts[0];
        String inCode = parts[1];
        // 通过入库单号反查 stockInId
        StockIn stockIn = stockInMapper.selectOne(new QueryWrapper<StockIn>().eq("in_code", inCode));
        if (stockIn == null) {
            throw new RuntimeException("入库单不存在: " + inCode);
        }
        // 按 item_code + stock_in_id 精确定位库存
        Stock stock = stockMapper.selectOne(new QueryWrapper<Stock>()
                .eq("item_code", itemCode)
                .eq("stock_in_id", stockIn.getInId()));
        if (stock == null) {
            throw new RuntimeException("库存记录不存在: " + inventoryKey);
        }
        return stock;
    }

    /**
     * 解析库存标识（物料编码_入库单号）
     *
     * @param inventoryKey 库存标识
     * @return [物料编码, 入库单号]
     */
    private String[] parseInventoryKey(String inventoryKey) {
        if (!StringUtils.hasText(inventoryKey)) {
            throw new RuntimeException("库存标识不能为空");
        }
        int sep = inventoryKey.indexOf('_');
        if (sep <= 0) {
            throw new RuntimeException("库存标识格式错误（应为：物料编码_入库单号）: " + inventoryKey);
        }
        String itemCode = inventoryKey.substring(0, sep);
        String inCode = inventoryKey.substring(sep + 1);
        if (!StringUtils.hasText(itemCode) || !StringUtils.hasText(inCode)) {
            throw new RuntimeException("库存标识格式错误（应为：物料编码_入库单号）: " + inventoryKey);
        }
        return new String[]{itemCode, inCode};
    }

    /**
     * 根据用户ID解析用户显示名称（真实姓名，无则回退登录账号）
     *
     * @param userId 用户ID
     * @return 用户显示名称
     */
    private String resolveUserName(Long userId) {
        if (userId == null) {
            return null;
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return null;
        }
        return StringUtils.hasText(user.getUserName()) ? user.getUserName() : user.getUserAccount();
    }

    // endregion
}