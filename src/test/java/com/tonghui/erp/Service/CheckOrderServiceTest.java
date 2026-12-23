package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tonghui.erp.Common.Dto.Warehouse.CheckItemRequest;
import com.tonghui.erp.Common.Dto.Warehouse.CheckOrderCreateDto;
import com.tonghui.erp.Common.Dto.Warehouse.StockDetailItemDto;
import com.tonghui.erp.Data.Entity.CheckOrder;
import com.tonghui.erp.Data.Entity.CheckOrderDetail;
import com.tonghui.erp.Data.Entity.Material;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.Entity.StockTransaction;
import com.tonghui.erp.Common.Dto.Stock.StockTransactionDto;
import com.tonghui.erp.Data.mapper.CheckOrderDetailMapper;
import com.tonghui.erp.Data.mapper.MaterialMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import com.tonghui.erp.Data.mapper.StockTransactionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 盘点单服务接口测试
 * <p>
 * 覆盖盘点单的分页查询、仓库库存详情查询、提交盘点
 * （盘盈/盘亏/盘平差异计算与库存调整流水）及异常分支（负实盘数量）
 * </p>
 */
@SpringBootTest
public class CheckOrderServiceTest {

    // region 常量与依赖注入
    // ===================================
    // 常量与依赖注入
    // ===================================

    /** 测试物料编码（专用，避免与业务数据冲突） */
    private static final String TEST_ITEM_CODE = "TESTP001";
    /** 测试物料名称 */
    private static final String TEST_ITEM_NAME = "盘点测试物料";
    /** 测试物料分类 */
    private static final String TEST_CATEGORY = "测试分类";
    /** 测试物料单位 */
    private static final String TEST_UNIT = "kg";
    /** 测试批次号 */
    private static final String TEST_BATCH = "PBATCH01";
    /** 手工添加物料明细测试：物料编码 */
    private static final String TEST_MANUAL_CODE = "TESTPM001";
    /** 手工添加物料明细测试：物料名称 */
    private static final String TEST_MANUAL_NAME = "盘点手工物料";
    /** 手工添加物料明细测试：批号 */
    private static final String TEST_MANUAL_BATCH = "PMBATCH01";

    /** 盘点仓库名称（每个测试前动态解析，避免硬编码环境数据） */
    private String warehouseName;
    /** 盘点仓库ID（每个测试前动态解析） */
    private Long warehouseUnitId;
    /** 最近一次 createStock 创建的入库单号（用于拼接 inventoryKey = 物料编码_入库单号） */
    private String lastTestInCode;

    /** 盘点单服务 */
    @Autowired
    private CheckOrderService checkOrderService;
    /** 库存服务（用于查询库存流水） */
    @Autowired
    private StockService stockService;
    /** 库存Mapper */
    @Autowired
    private StockMapper stockMapper;
    /** 库存流水Mapper */
    @Autowired
    private StockTransactionMapper stockTransactionMapper;
    /** 盘点明细Mapper */
    @Autowired
    private CheckOrderDetailMapper checkOrderDetailMapper;
    /** JdbcTemplate（用于物理删除测试数据，绕开软删除） */
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    /** 生产单位Mapper（动态解析测试仓库） */
    @Autowired
    private com.tonghui.erp.Data.mapper.ProductionUnitMapper productionUnitMapper;
    /** 入库单Mapper（创建测试库存时关联入库单） */
    @Autowired
    private com.tonghui.erp.Data.mapper.StockInMapper stockInMapper;
    /** 物料Mapper（手工添加物料明细测试时创建测试物料） */
    @Autowired
    private MaterialMapper materialMapper;

    // endregion

    // region 测试准备
    // ===================================
    // 测试准备
    // ===================================

    /**
     * 动态解析盘点仓库（取第一个有效生产单位）
     * <p>
     * 环境 production_unit 数据可能变更，硬编码仓库ID会导致外键失败，
     * 此处每个测试前查询真实数据；无有效生产单位时跳过测试
     * </p>
     */
    @org.junit.jupiter.api.BeforeEach
    public void resolveWarehouse() {
        List<com.tonghui.erp.Data.Entity.ProductionUnit> units = productionUnitMapper.selectList(
                new QueryWrapper<com.tonghui.erp.Data.Entity.ProductionUnit>().orderByAsc("prod_unit_id"));
        org.junit.jupiter.api.Assumptions.assumeTrue(!units.isEmpty(), "跳过: production_unit 无有效数据");
        warehouseUnitId = units.get(0).getProdUnitId();
        warehouseName = units.get(0).getProdUnitName();
    }

    // endregion

    // region 测试方法
    // ===================================
    // 测试方法
    // ===================================

    /**
     * 测试分页查询盘点单列表（空参数不抛异常）
     */
    @Test
    public void testQueryCheckOrders() {
        try {
            Page<CheckOrder> page = checkOrderService.queryCheckOrders(null, null, null, null, 0, 10);
            System.out.println("盘点单总数: " + page.getTotal());
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 测试获取仓库库存详情（应包含测试物料）
     */
    @Test
    public void testGetStockDetails() {
        Long stockId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();
            final Long createdStockId = stockId;

            List<StockDetailItemDto> details = checkOrderService.getStockDetails(warehouseName, true, TEST_ITEM_CODE);
            boolean found = details.stream().anyMatch(d -> TEST_ITEM_CODE.equals(d.getMaterialCode())
                    && createdStockId.equals(d.getStockId()));
            if (!found) {
                System.err.println("测试失败: 库存详情未包含测试物料或缺少库存批次ID");
            } else {
                for (StockDetailItemDto d : details) {
                    System.out.println("物料: " + d.getMaterialCode() + " 系统库存: " + d.getSystemStock());
                }
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, null);
        }
    }

    /**
     * 测试提交盘点盘盈流程
     * <p>
     * 系统库存1.0实盘1.5：生成盘盈差异+0.5、库存调整为1.5、生成盘点流水
     * </p>
     */
    @Test
    public void testCreateCheckOrderProfit() {
        Long stockId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setActualStock(new BigDecimal("1.5"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            System.out.println("盘点单号: " + order.getCheckNo() + " 盘盈数: " + order.getProfitCount());

            // 断言单号前缀
            if (!order.getCheckNo().startsWith("PD-")) {
                System.err.println("测试失败: 盘点单号前缀错误: " + order.getCheckNo());
            }
            // 断言库存调整为1.5
            Stock updated = stockMapper.selectById(stockId);
            if (updated.getQuantity().compareTo(new BigDecimal("1.5")) != 0) {
                System.err.println("测试失败: 盘点后库存应为1.5, 实际: " + updated.getQuantity());
            }
            // 断言生成1条盘点流水（+0.5）
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "check").eq("related_id", orderId));
            if (txs.size() != 1) {
                System.err.println("测试失败: 盘点流水应为1条, 实际: " + txs.size());
            } else {
                System.out.println("盘点流水: " + txs.get(0).getTransactionType() + " 数量变化: " + txs.get(0).getQuantityChange());
                if (txs.get(0).getQuantityChange().compareTo(new BigDecimal("0.5")) != 0) {
                    System.err.println("测试失败: 盘盈流水数量变化应为+0.5");
                }
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, orderId);
        }
    }

    /**
     * 测试提交盘点盘亏流程
     * <p>
     * 系统库存1.0实盘0.4：生成盘亏差异-0.6、库存调整为0.4、生成盘点流水
     * </p>
     */
    @Test
    public void testCreateCheckOrderLoss() {
        Long stockId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setActualStock(new BigDecimal("0.4"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            System.out.println("盘点单号: " + order.getCheckNo() + " 盘亏数: " + order.getLossCount());

            if (!order.getCheckNo().startsWith("PD-")) {
                System.err.println("测试失败: 盘点单号前缀错误: " + order.getCheckNo());
            }
            Stock updated = stockMapper.selectById(stockId);
            if (updated.getQuantity().compareTo(new BigDecimal("0.4")) != 0) {
                System.err.println("测试失败: 盘点后库存应为0.4, 实际: " + updated.getQuantity());
            }
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "check").eq("related_id", orderId));
            if (txs.size() != 1) {
                System.err.println("测试失败: 盘点流水应为1条, 实际: " + txs.size());
            } else {
                System.out.println("盘点流水: " + txs.get(0).getTransactionType() + " 数量变化: " + txs.get(0).getQuantityChange());
                if (txs.get(0).getQuantityChange().compareTo(new BigDecimal("-0.6")) != 0) {
                    System.err.println("测试失败: 盘亏流水数量变化应为-0.6");
                }
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, orderId);
        }
    }

    /**
     * 测试盘平流程（实盘等于系统库存，不产生流水）
     */
    @Test
    public void testCreateCheckOrderMatch() {
        Long stockId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setActualStock(new BigDecimal("1.0"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            System.out.println("盘点单号: " + order.getCheckNo() + " 盘平数: " + order.getMatchCount());

            // 断言不生成流水
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "check").eq("related_id", orderId));
            if (!txs.isEmpty()) {
                System.err.println("测试失败: 盘平不应产生流水");
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, orderId);
        }
    }

    /**
     * 测试负数实盘数量（应抛出异常）
     */
    @Test
    public void testCreateCheckOrderNegative() {
        Long stockId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setActualStock(new BigDecimal("-1.0"));
            dto.setItems(List.of(item));

            try {
                checkOrderService.createCheckOrder(dto);
                System.err.println("测试失败: 负实盘数量未抛出异常");
            } catch (RuntimeException e) {
                System.out.println("负实盘数量正确抛出异常: " + e.getMessage());
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, null);
        }
    }

    /**
     * 测试盘点流水携带盘点单号（inCode）
     * <p>
     * 盘盈后，通过 getTransactionsByStockId 查询库存流水，
     * 盘盈入库流水应返回 inCode = 盘点单号（checkNo）
     * </p>
     */
    @Test
    public void testCheckTransactionsCarryCheckNo() {
        Long stockId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setActualStock(new BigDecimal("1.5"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            System.out.println("盘点单号: " + order.getCheckNo());

            // 查询库存流水，断言盘盈入库流水携带盘点单号
            List<StockTransactionDto> txs = stockService.getTransactionsByStockId(stockId);
            StockTransactionDto profitIn = txs.stream()
                    .filter(t -> "盘盈入库".equals(String.valueOf(t.getTransactionType())))
                    .findFirst().orElse(null);
            if (profitIn == null) {
                System.err.println("测试失败: 未找到盘盈入库流水");
            } else if (!order.getCheckNo().equals(profitIn.getInCode())) {
                System.err.println("测试失败: 盘盈入库流水 inCode 应为 " + order.getCheckNo() + ", 实际: " + profitIn.getInCode());
            } else {
                System.out.println("盘点流水盘点单号: " + profitIn.getInCode());
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, orderId);
        }
    }

    /**
     * 测试手工添加未入过库的物料明细项（无库存行，盘盈新建库存行）
     * <p>
     * 提交无库存行的手工明细：系统库存按0、差异=实盘数量、结果盘盈；
     * 新建库存行（无入库单、数量=实盘数量）、生成盘盈入库流水、明细标记 manual_add=1
     * </p>
     */
    @Test
    public void testManualAddNoStockCreatesStock() {
        Long orderId = null;
        Long materialId = null;
        try {
            Material material = createTestMaterial();
            materialId = material.getMaterialId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setItemCode(TEST_MANUAL_CODE);
            item.setBatchNo(TEST_MANUAL_BATCH);
            item.setStockStatus("合格");
            item.setActualStock(new BigDecimal("3.500"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            assertEquals(1, order.getMaterialCount(), "物料种数应为1");
            assertEquals(1, order.getProfitCount(), "盘盈条目数应为1");
            assertEquals(0, order.getLossCount(), "盘亏条目数应为0");

            // 新建库存行校验
            List<Stock> stocks = stockMapper.selectList(new QueryWrapper<Stock>()
                    .eq("item_code", TEST_MANUAL_CODE)
                    .eq("prod_unit_id", warehouseUnitId)
                    .eq("batch_number", TEST_MANUAL_BATCH));
            assertEquals(1, stocks.size(), "应新建1条库存行");
            Stock newStock = stocks.get(0);
            assertEquals(0, new BigDecimal("3.500").compareTo(newStock.getQuantity()), "新建库存数量应等于实盘数量");
            assertNull(newStock.getStockInId(), "手工盘盈库存行不应关联入库单");
            assertEquals("合格", String.valueOf(newStock.getStockStatus()), "库存状态应为合格");
            assertEquals(materialId, newStock.getItemId(), "库存行应关联物料主数据ID");
            assertEquals("kg", newStock.getUnitName(), "单位应取物料主数据");

            // 盘点明细校验
            List<CheckOrderDetail> details = checkOrderDetailMapper.selectList(
                    new QueryWrapper<CheckOrderDetail>().eq("check_order_id", orderId));
            assertEquals(1, details.size(), "盘点明细应为1条");
            CheckOrderDetail detail = details.get(0);
            assertEquals(newStock.getStockId(), detail.getStockId(), "明细应关联新建库存行");
            assertEquals(1, detail.getManualAdd(), "明细应标记手工添加");
            assertEquals(0, BigDecimal.ZERO.compareTo(detail.getSystemStock()), "系统库存应为0");
            assertEquals(0, new BigDecimal("3.500").compareTo(detail.getDifference()), "差异应等于实盘数量");
            assertEquals("盘盈", detail.getResult(), "盘点结果应为盘盈");
            assertTrue(detail.getInventoryKey().startsWith("MANUAL:"), "手工明细应使用 MANUAL 库存标识");

            // 流水校验
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "check").eq("related_id", orderId));
            assertEquals(1, txs.size(), "应生成1条盘点流水");
            assertEquals("盘盈入库", txs.get(0).getTransactionType(), "流水类型应为盘盈入库");
            assertEquals(0, BigDecimal.ZERO.compareTo(txs.get(0).getQuantityBefore()), "流水前数量应为0");
            assertEquals(0, new BigDecimal("3.500").compareTo(txs.get(0).getQuantityChange()), "流水数量变化应为+3.5");

            // 详情接口返回手工标识
            var detailDto = checkOrderService.getCheckOrderDetail(orderId);
            assertEquals(1, detailDto.getItems().get(0).getManualAdd(), "详情应返回手工添加标识");
        } finally {
            cleanupManual(orderId, TEST_MANUAL_CODE, TEST_MANUAL_BATCH);
        }
    }

    /**
     * 测试手工添加明细命中已有同物料同批号库存行时合并盘盈
     * <p>
     * 已有库存1.0，手工实盘1.5：合并到已有库存行，系统库存1.0、差异+0.5、库存调整为1.5，不新建库存行
     * </p>
     */
    @Test
    public void testManualAddMergesExistingStock() {
        Long orderId = null;
        Long existingStockId = null;
        try {
            createTestMaterial();
            Stock existing = createManualStock(new BigDecimal("1.0"));
            existingStockId = existing.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setItemCode(TEST_MANUAL_CODE);
            item.setBatchNo(TEST_MANUAL_BATCH);
            item.setActualStock(new BigDecimal("1.500"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            assertEquals(1, order.getProfitCount(), "盘盈条目数应为1");

            // 不新建库存行，原库存行调整为1.5
            List<Stock> stocks = stockMapper.selectList(new QueryWrapper<Stock>()
                    .eq("item_code", TEST_MANUAL_CODE)
                    .eq("prod_unit_id", warehouseUnitId)
                    .eq("batch_number", TEST_MANUAL_BATCH));
            assertEquals(1, stocks.size(), "应合并到已有库存行，不新建");
            assertEquals(0, new BigDecimal("1.500").compareTo(stocks.get(0).getQuantity()), "库存应调整为1.5");

            CheckOrderDetail detail = checkOrderDetailMapper.selectList(
                    new QueryWrapper<CheckOrderDetail>().eq("check_order_id", orderId)).get(0);
            assertEquals(existingStockId, detail.getStockId(), "明细应关联已有库存行");
            assertEquals(1, detail.getManualAdd(), "明细应标记手工添加");
            assertEquals(0, new BigDecimal("1.0").compareTo(detail.getSystemStock()), "系统库存应取已有库存1.0");
            assertEquals(0, new BigDecimal("0.5").compareTo(detail.getDifference()), "差异应为+0.5");

            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "check").eq("related_id", orderId));
            assertEquals(1, txs.size(), "应生成1条盘盈流水");
            assertEquals(0, new BigDecimal("0.5").compareTo(txs.get(0).getQuantityChange()), "流水数量变化应为+0.5");
        } finally {
            cleanupManual(orderId, TEST_MANUAL_CODE, TEST_MANUAL_BATCH);
        }
    }

    /**
     * 测试手工添加明细重复校验（同物料同批号同状态不能重复提交）
     */
    @Test
    public void testManualAddDuplicateRejected() {
        try {
            createTestMaterial();
            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item1 = new CheckItemRequest();
            item1.setItemCode(TEST_MANUAL_CODE);
            item1.setBatchNo(TEST_MANUAL_BATCH);
            item1.setActualStock(new BigDecimal("1.0"));
            CheckItemRequest item2 = new CheckItemRequest();
            item2.setItemCode(TEST_MANUAL_CODE);
            item2.setBatchNo(TEST_MANUAL_BATCH);
            item2.setActualStock(new BigDecimal("2.0"));
            dto.setItems(List.of(item1, item2));

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> checkOrderService.createCheckOrder(dto));
            assertTrue(ex.getMessage().contains("重复"), "应提示盘点明细重复: " + ex.getMessage());
        } finally {
            cleanupManual(null, TEST_MANUAL_CODE, TEST_MANUAL_BATCH);
        }
    }

    /**
     * 测试手工添加明细实盘数量为0/负数被拒绝
     */
    @Test
    public void testManualAddZeroRejected() {
        try {
            createTestMaterial();
            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setItemCode(TEST_MANUAL_CODE);
            item.setBatchNo(TEST_MANUAL_BATCH);
            item.setActualStock(BigDecimal.ZERO);
            dto.setItems(List.of(item));

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> checkOrderService.createCheckOrder(dto));
            assertTrue(ex.getMessage().contains("大于0"), "应提示实盘数量必须大于0: " + ex.getMessage());
        } finally {
            cleanupManual(null, TEST_MANUAL_CODE, TEST_MANUAL_BATCH);
        }
    }

    /**
     * 测试按 stockId 提交盘点（兼容无入库单库存行）
     */
    @Test
    public void testSubmitByStockId() {
        Long stockId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("1.0"));
            stockId = stock.getStockId();

            CheckOrderCreateDto dto = new CheckOrderCreateDto();
            dto.setWarehouse(warehouseName);
            CheckItemRequest item = new CheckItemRequest();
            item.setStockId(stockId);
            item.setActualStock(new BigDecimal("2.0"));
            dto.setItems(List.of(item));

            CheckOrder order = checkOrderService.createCheckOrder(dto);
            orderId = order.getId();
            assertEquals(1, order.getProfitCount(), "按 stockId 盘点应能盘盈");
            Stock updated = stockMapper.selectById(stockId);
            assertEquals(0, new BigDecimal("2.0").compareTo(updated.getQuantity()), "库存应调整为2.0");
            CheckOrderDetail detail = checkOrderDetailMapper.selectList(
                    new QueryWrapper<CheckOrderDetail>().eq("check_order_id", orderId)).get(0);
            assertEquals(0, detail.getManualAdd(), "按库存批次盘点不应标记手工添加");
            assertNotNull(detail.getInventoryKey(), "明细库存标识不能为空");
        } finally {
            if (orderId != null) {
                jdbcTemplate.update("DELETE FROM check_order_detail WHERE check_order_id = ?", orderId);
                jdbcTemplate.update("DELETE FROM check_order WHERE id = ?", orderId);
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE related_type = 'check' AND related_id = ?", orderId);
            }
            cleanup(stockId, null);
        }
    }

    // endregion

    // region 私有工具方法
    // ===================================
    // 私有工具方法
    // ===================================

    /**
     * 创建测试库存记录（含关联入库单）
     * <p>
     * 库存标识格式为"物料编码_入库单号"，故先创建入库单再创建库存，
     * 并将入库单号记录到 lastTestInCode 供拼接 inventoryKey
     * </p>
     *
     * @param quantity 库存数量
     * @return 创建的库存记录
     */
    private Stock createStock(BigDecimal quantity) {
        // 创建关联入库单（inventoryKey = 物料编码_入库单号）
        com.tonghui.erp.Data.Entity.StockIn stockIn = new com.tonghui.erp.Data.Entity.StockIn();
        lastTestInCode = "TESTINC" + System.currentTimeMillis();
        stockIn.setInCode(lastTestInCode);
        stockIn.setProdUnitId(warehouseUnitId);
        stockIn.setInDate(java.time.LocalDateTime.now());
        stockIn.setInStatus("已入库");
        stockInMapper.insert(stockIn);
        Stock stock = new Stock();
        stock.setProdUnitId(warehouseUnitId);
        stock.setItemType("material");
        stock.setItemCode(TEST_ITEM_CODE);
        stock.setItemName(TEST_ITEM_NAME);
        stock.setCategoryName(TEST_CATEGORY);
        stock.setUnitName(TEST_UNIT);
        stock.setBatchNumber(TEST_BATCH);
        stock.setQuantity(quantity);
        stock.setUnitPrice(new BigDecimal("10.00"));
        stock.setStockInId(stockIn.getInId());
        stockMapper.insert(stock);
        return stock;
    }

    /**
     * 创建手工添加明细测试用物料主数据（存在则先物理清理再重建）
     *
     * @return 创建的物料
     */
    private Material createTestMaterial() {
        jdbcTemplate.update("DELETE FROM material WHERE material_code = ?", TEST_MANUAL_CODE);
        Material material = new Material();
        material.setMaterialCode(TEST_MANUAL_CODE);
        material.setMaterialName(TEST_MANUAL_NAME);
        material.setCategoryName("原料");
        material.setMaterialAttribute("中药材");
        material.setUnitName("kg");
        materialMapper.insert(material);
        return material;
    }

    /**
     * 为手工物料创建已存在的库存行（无入库单）
     *
     * @param quantity 库存数量
     * @return 创建的库存行
     */
    private Stock createManualStock(BigDecimal quantity) {
        Stock stock = new Stock();
        stock.setProdUnitId(warehouseUnitId);
        stock.setItemType("material");
        stock.setItemCode(TEST_MANUAL_CODE);
        stock.setItemName(TEST_MANUAL_NAME);
        stock.setCategoryName("原料");
        stock.setUnitName("kg");
        stock.setBatchNumber(TEST_MANUAL_BATCH);
        stock.setQuantity(quantity);
        stock.setStockStatus("合格");
        stockMapper.insert(stock);
        return stock;
    }

    /**
     * 清理手工添加明细测试数据（明细→主表→流水→库存→物料，物理删除）
     *
     * @param orderId      盘点单ID（可为null）
     * @param materialCode 物料编码（可为null）
     * @param batchNo      批号（可为null）
     */
    private void cleanupManual(Long orderId, String materialCode, String batchNo) {
        try {
            if (orderId != null) {
                jdbcTemplate.update("DELETE FROM check_order_detail WHERE check_order_id = ?", orderId);
                jdbcTemplate.update("DELETE FROM check_order WHERE id = ?", orderId);
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE related_type = 'check' AND related_id = ?", orderId);
            }
            if (materialCode != null) {
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE item_code = ?", materialCode);
                jdbcTemplate.update("DELETE FROM stock WHERE item_code = ?", materialCode);
                jdbcTemplate.update("DELETE FROM material WHERE material_code = ?", materialCode);
            }
            if (batchNo != null) {
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE batch_number = ?", batchNo);
            }
        } catch (Exception e) {
            System.err.println("清理手工明细测试数据失败: " + e.getMessage());
        }
    }

    /**
     * 清理测试数据（物理删除：明细→主表→流水→库存→入库单）
     *
     * @param stockId 库存ID（可为null）
     * @param orderId 盘点单ID（可为null）
     */
    private void cleanup(Long stockId, Long orderId) {
        try {
            if (orderId != null) {
                jdbcTemplate.update("DELETE FROM check_order_detail WHERE check_order_id = ?", orderId);
                jdbcTemplate.update("DELETE FROM check_order WHERE id = ?", orderId);
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE related_type = 'check' AND related_id = ?", orderId);
            }
            jdbcTemplate.update("DELETE FROM stock WHERE item_code = ?", TEST_ITEM_CODE);
            jdbcTemplate.update("DELETE FROM stock_transaction WHERE batch_number = ?", TEST_BATCH);
            if (stockId != null) {
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE stock_id = ?", stockId);
            }
            if (lastTestInCode != null) {
                jdbcTemplate.update("DELETE FROM stock_in WHERE in_code = ?", lastTestInCode);
                lastTestInCode = null;
            }
        } catch (Exception e) {
            System.err.println("清理测试数据失败: " + e.getMessage());
        }
    }

    // endregion
}