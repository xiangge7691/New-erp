package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Warehouse.AvailableOutOrderDto;
import com.tonghui.erp.Common.Dto.Warehouse.OutOrderMaterialDto;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnItemRequest;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnOrderCreateDto;
import com.tonghui.erp.Common.Dto.Stock.StockOutWithDetailsDto;
import com.tonghui.erp.Common.Dto.Stock.StockTransactionDto;
import com.tonghui.erp.Data.Entity.ReturnOrder;
import com.tonghui.erp.Data.Entity.ReturnOrderDetail;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.Entity.StockOut;
import com.tonghui.erp.Data.Entity.StockOutDetail;
import com.tonghui.erp.Data.Entity.StockTransaction;
import com.tonghui.erp.Data.mapper.ReturnOrderDetailMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import com.tonghui.erp.Data.mapper.StockOutDetailMapper;
import com.tonghui.erp.Data.mapper.StockOutMapper;
import com.tonghui.erp.Data.mapper.StockTransactionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退库单服务接口测试
 * <p>
 * 覆盖退库单的分页查询、可退库出库单/出库物料查询、
 * 新增退库（库存回增与流水生成、库存重建）及异常分支（超可退数量退库）
 * </p>
 */
@SpringBootTest
public class ReturnOrderServiceTest {

    // region 常量与依赖注入
    // ===================================
    // 常量与依赖注入
    // ===================================

    /** 测试物料编码（专用，避免与业务数据冲突） */
    private static final String TEST_ITEM_CODE = "TESTR001";
    /** 测试物料名称 */
    private static final String TEST_ITEM_NAME = "退库测试物料";
    /** 测试物料分类 */
    private static final String TEST_CATEGORY = "测试分类";
    /** 测试物料单位 */
    private static final String TEST_UNIT = "kg";
    /** 测试批次号 */
    private static final String TEST_BATCH = "RBATCH01";
    /** 测试出库单号（动态唯一，避免软删除残留与唯一索引冲突） */
    private final String testOutCode = "TESTCK" + System.currentTimeMillis();
    /** 测试生产计划编号（动态唯一） */
    private final String testPlanNo = "TESTPLANR" + System.currentTimeMillis();
    /** 测试生产计划名称 */
    private static final String TEST_PLAN_NAME = "退库测试计划单";

    /** 仓库名称（每个测试前动态解析，避免硬编码环境数据） */
    private String warehouseName;
    /** 仓库ID（每个测试前动态解析） */
    private Long warehouseUnitId;
    /** 最近一次 createStock 创建的入库单号（用于拼接 inventoryKey = 物料编码_入库单号） */
    private String lastTestInCode;

    /** 退库单服务 */
    @Autowired
    private ReturnOrderService returnOrderService;
    /** 库存服务（用于查询库存流水） */
    @Autowired
    private StockService stockService;
    /** 库存Mapper */
    @Autowired
    private StockMapper stockMapper;
    /** 库存流水Mapper */
    @Autowired
    private StockTransactionMapper stockTransactionMapper;
    /** 退库明细Mapper */
    @Autowired
    private ReturnOrderDetailMapper returnOrderDetailMapper;
    /** 出库单Mapper */
    @Autowired
    private StockOutMapper stockOutMapper;
    /** 出库明细Mapper */
    @Autowired
    private StockOutDetailMapper stockOutDetailMapper;
    /** 生产计划Mapper（创建生产计划主数据以验证计划名称回填） */
    @Autowired
    private com.tonghui.erp.Data.mapper.ProductionPlanMapper productionPlanMapper;
    /** 出库单服务（验证出库明细返回仓库名称） */
    @Autowired
    private StockOutService stockOutService;
    /** JdbcTemplate（用于物理删除测试数据，绕开软删除） */
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    /** 生产单位Mapper（动态解析测试仓库） */
    @Autowired
    private com.tonghui.erp.Data.mapper.ProductionUnitMapper productionUnitMapper;
    /** 入库单Mapper（创建测试库存时关联入库单） */
    @Autowired
    private com.tonghui.erp.Data.mapper.StockInMapper stockInMapper;

    // endregion

    // region 测试准备
    // ===================================
    // 测试准备
    // ===================================

    /**
     * 动态解析退库仓库（取第一个有效生产单位）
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
     * 测试分页查询退库单列表（空参数不抛异常）
     */
    @Test
    public void testQueryReturnOrders() {
        try {
            Page<ReturnOrder> page = returnOrderService.queryReturnOrders(
                    null, null, null, null, null, null, null, null, null, 0, 10);
            System.out.println("退库单总数: " + page.getTotal());
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 测试可退库出库单与出库物料查询
     * <p>
     * 造出库单（生产领料出库3.0）：可退总量应为3.0，物料可退数量应为3.0
     * </p>
     */
    @Test
    public void testGetAvailableOutOrdersAndMaterials() {
        Long stockId = null;
        Long outId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            // 可退库出库单列表
            List<AvailableOutOrderDto> outOrders = returnOrderService.getAvailableOutOrders();
            AvailableOutOrderDto match = outOrders.stream()
                    .filter(o -> testOutCode.equals(o.getOutOrderNo())).findFirst().orElse(null);
            if (match == null) {
                System.err.println("测试失败: 可退出库单列表未包含测试出库单");
            } else {
                System.out.println("出库单: " + match.getOutOrderNo() + " 可退总量: " + match.getTotalAvailableQuantity());
                if (match.getTotalAvailableQuantity().compareTo(new BigDecimal("3.0")) != 0) {
                    System.err.println("测试失败: 可退总量应为3.0, 实际: " + match.getTotalAvailableQuantity());
                }
            }

            // 出库物料明细
            List<OutOrderMaterialDto> materials = returnOrderService.getOutOrderMaterials(testOutCode);
            if (materials.isEmpty()) {
                System.err.println("测试失败: 出库物料明细为空");
            } else {
                OutOrderMaterialDto m = materials.get(0);
                System.out.println("物料标识: " + m.getInventoryKey() + " 可退数量: " + m.getAvailableQuantity());
                if (m.getAvailableQuantity().compareTo(new BigDecimal("3.0")) != 0) {
                    System.err.println("测试失败: 物料可退数量应为3.0, 实际: " + m.getAvailableQuantity());
                }
                String expectedKey = TEST_ITEM_CODE + "_" + lastTestInCode;
                if (!expectedKey.equals(m.getInventoryKey())) {
                    System.err.println("测试失败: 库存标识应为: " + expectedKey + ", 实际: " + m.getInventoryKey());
                }
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, null);
        }
    }

    /**
     * 测试新增退库单（草稿）与确认退库（已完成）的库存入账流程（原库存行存在，数量累加）
     * <p>
     * 造库存5.0、出库明细3.0，退库1.0：
     * 草稿时库存不变5.0、无流水，可退数量展示为2.0（草稿占用额度）；
     * 确认后库存变为6.0、生成退库流水+1.0、状态变为已完成
     * </p>
     */
    @Test
    public void testCreateReturnOrder() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            dto.setRemark("接口测试退库");
            dto.setReturnRoom("一车间退料间");
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));

            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();
            System.out.println("退库单号: " + order.getReturnNo());

            // 草稿状态：不归库存
            org.junit.jupiter.api.Assertions.assertEquals("草稿", order.getStatus(), "新增退库单状态应为草稿");
            // 退料间字段随单落库并在详情返回
            org.junit.jupiter.api.Assertions.assertEquals("一车间退料间", order.getReturnRoom(), "退料间应随单保存");
            org.junit.jupiter.api.Assertions.assertEquals("一车间退料间",
                    returnOrderService.getReturnOrderDetail(orderId).getReturnRoom(), "详情应返回退料间");
            Stock draftStock = stockMapper.selectById(stockId);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    draftStock.getQuantity().compareTo(new BigDecimal("5.0")), "草稿退库不应改变库存");
            List<StockTransaction> draftTxs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "return").eq("related_id", orderId));
            org.junit.jupiter.api.Assertions.assertTrue(draftTxs.isEmpty(), "草稿退库不应生成库存流水");
            // 草稿占用可退额度：可退数量应为2.0
            OutOrderMaterialDto draftMaterials = returnOrderService.getOutOrderMaterials(testOutCode).get(0);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    draftMaterials.getAvailableQuantity().compareTo(new BigDecimal("2.0")),
                    "草稿退库后可用数量应为2.0");

            // 确认退库：状态已完成，库存入账
            ReturnOrder confirmed = returnOrderService.confirmReturnOrder(orderId);
            org.junit.jupiter.api.Assertions.assertEquals("已完成", confirmed.getStatus(), "确认后状态应为已完成");
            Stock updated = stockMapper.selectById(stockId);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    updated.getQuantity().compareTo(new BigDecimal("6.0")), "退库后库存应为6.0");
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "return").eq("related_id", orderId));
            org.junit.jupiter.api.Assertions.assertEquals(txs.size(), 1, "应生成1条退库流水");
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    txs.get(0).getQuantityChange().compareTo(new BigDecimal("1.0")), "退库流水数量变化应为+1.0");
            // 确认后可退数量仍为2.0
            OutOrderMaterialDto m = returnOrderService.getOutOrderMaterials(testOutCode).get(0);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    m.getAvailableQuantity().compareTo(new BigDecimal("2.0")), "确认后可用数量应为2.0");
            System.out.println("退库后可退数量: " + m.getAvailableQuantity());
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试确认退库时原库存行已删除（库存重建）
     * <p>
     * 出库后库存行被删（模拟出库清零删除），草稿不重建，确认退库1.0应重建库存行1.0
     * </p>
     */
    @Test
    public void testCreateReturnOrderRebuildStock() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));
            // 删除库存行，模拟出库清零后删除
            stockMapper.deleteById(stockId);

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));

            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();
            System.out.println("退库单号: " + order.getReturnNo());

            // 草稿不重建库存
            Stock draftStock = stockMapper.selectOne(new QueryWrapper<Stock>()
                    .eq("prod_unit_id", warehouseUnitId)
                    .eq("item_code", TEST_ITEM_CODE)
                    .eq("batch_number", TEST_BATCH)
                    .eq("is_deleted", 0));
            org.junit.jupiter.api.Assertions.assertNull(draftStock, "草稿退库不应重建库存行");

            // 确认后退库重建库存1.0
            returnOrderService.confirmReturnOrder(orderId);
            Stock rebuilt = stockMapper.selectOne(new QueryWrapper<Stock>()
                    .eq("prod_unit_id", warehouseUnitId)
                    .eq("item_code", TEST_ITEM_CODE)
                    .eq("batch_number", TEST_BATCH)
                    .eq("is_deleted", 0));
            org.junit.jupiter.api.Assertions.assertNotNull(rebuilt, "确认退库后应重建库存行");
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    rebuilt.getQuantity().compareTo(new BigDecimal("1.0")), "重建库存应为1.0");
            System.out.println("重建库存数量: " + rebuilt.getQuantity());
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试超可退数量退库（应抛出异常）
     */
    @Test
    public void testCreateReturnOrderOverAvailable() {
        Long stockId = null;
        Long outId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("4.0"));
            dto.setItems(List.of(item));

            try {
                returnOrderService.createReturnOrder(dto);
                System.err.println("测试失败: 超可退数量退库未抛出异常");
            } catch (RuntimeException e) {
                System.out.println("超可退数量正确抛出异常: " + e.getMessage());
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, null);
        }
    }

    /**
     * 测试退库单列表查询回填生产计划名称（productionPlanName）
     * <p>
     * 创建带生产计划编号的退库单，列表查询时按编号关联 production_plan 解析计划名称
     * </p>
     */
    @Test
    public void testQueryReturnOrdersFillsProductionPlanName() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            // 创建生产计划主数据（用于解析计划名称）
            com.tonghui.erp.Data.Entity.ProductionPlan plan = new com.tonghui.erp.Data.Entity.ProductionPlan();
            plan.setPlanNumber(testPlanNo);
            plan.setPlanName(TEST_PLAN_NAME);
            plan.setPreparationCode("TESTP1");
            plan.setPreparationName("测试制剂");
            plan.setPlanQuantity(new BigDecimal("1"));
            plan.setPlanType("生产计划");
            productionPlanMapper.insert(plan);

            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));
            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();

            // 列表查询，断言生产计划名称被解析回填
            Page<ReturnOrder> page = returnOrderService.queryReturnOrders(
                    testOutCode, null, null, null, null, null, null, null, null, 0, 10);
            ReturnOrder hit = page.getRecords().stream()
                    .filter(r -> testOutCode.equals(r.getOutOrderNo()))
                    .findFirst().orElse(null);
            if (hit == null) {
                System.err.println("测试失败: 未查询到退库单");
            } else if (!TEST_PLAN_NAME.equals(hit.getProductionPlanName())) {
                System.err.println("测试失败: 生产计划名称应为 " + TEST_PLAN_NAME + ", 实际: " + hit.getProductionPlanName());
            } else {
                System.out.println("退库单生产计划名称: " + hit.getProductionPlanName());
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
            jdbcTemplate.update("DELETE FROM production_plan WHERE plan_number = ?", testPlanNo);
        }
    }

    /**
     * 测试按退库人/验收人/审核人与退库时间搜索退库单
     * <p>
     * 创建带姓名与指定退库时间的退库单，验证：
     * 1) 姓名模糊搜索可命中；
     * 2) 退库时间范围内可命中；
     * 3) 退库时间范围外不命中。
     * </p>
     */
    @Test
    public void testQueryReturnOrdersByPersonAndReturnTime() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            dto.setReturnPersonName("测试退库人");
            dto.setAcceptorName("测试验收人");
            dto.setReviewerName("测试审核人");
            dto.setReturnTime(LocalDateTime.of(2026, 10, 15, 10, 30));
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));
            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();
            final Long createdOrderId = orderId;

            // 1) 姓名模糊搜索应命中
            Page<ReturnOrder> byPerson = returnOrderService.queryReturnOrders(
                    null, null, null, "退库人", "验收人", "审核人", null, null, null, 0, 10);
            boolean personHit = byPerson.getRecords().stream()
                    .anyMatch(r -> createdOrderId.equals(r.getId()));
            org.junit.jupiter.api.Assertions.assertTrue(personHit,
                    "按退库人/验收人/审核人搜索应命中测试退库单");

            // 2) 退库时间范围内应命中
            Page<ReturnOrder> byTime = returnOrderService.queryReturnOrders(
                    null, null, null, null, null, null,
                    "2026-10-15 00:00:00", "2026-10-15 23:59:59", null, 0, 10);
            boolean timeHit = byTime.getRecords().stream()
                    .anyMatch(r -> createdOrderId.equals(r.getId()));
            org.junit.jupiter.api.Assertions.assertTrue(timeHit,
                    "按退库时间范围搜索应命中测试退库单");

            // 3) 退库时间范围外不应命中
            Page<ReturnOrder> outOfRange = returnOrderService.queryReturnOrders(
                    null, null, null, null, null, null,
                    "2026-10-16 00:00:00", "2026-10-16 23:59:59", null, 0, 10);
            boolean outHit = outOfRange.getRecords().stream()
                    .anyMatch(r -> createdOrderId.equals(r.getId()));
            org.junit.jupiter.api.Assertions.assertFalse(outHit,
                    "退库时间范围外不应命中测试退库单");

            System.out.println("退库人/验收人/审核人/退库时间搜索验证通过");
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试出库单高级查询（带明细）返回明细仓库名称（warehouseName）
     * <p>
     * 出库明细携带生产单位ID，searchWithDetails 应解析出仓库名称
     * </p>
     */
    @Test
    public void testStockOutSearchReturnsDetailWarehouseName() {
        Long stockId = null;
        Long outId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            // 高级查询出库单（带明细），断言明细仓库名称被回填
            StockOut query = new StockOut();
            query.setOutCode(testOutCode);
            PagedResult<StockOutWithDetailsDto> result = stockOutService.searchWithDetails(
                    query, null, null, null, null, null, null, null, 0, 10);
            if (result.getItems().isEmpty()) {
                System.err.println("测试失败: 未查询到出库单 " + testOutCode);
                return;
            }
            StockOutWithDetailsDto dto = result.getItems().get(0);
            if (!testOutCode.equals(dto.getOutCode())) {
                System.err.println("测试失败: 查询出库单号不符: " + dto.getOutCode());
            } else {
                System.out.println("查询出库单号: " + dto.getOutCode());
            }
            if (dto.getDetails().isEmpty()) {
                System.err.println("测试失败: 出库明细为空");
            } else {
                String name = dto.getDetails().get(0).getWarehouseName();
                if (!warehouseName.equals(name)) {
                    System.err.println("测试失败: 明细仓库名称应为 " + warehouseName + ", 实际: " + name);
                } else {
                    System.out.println("明细仓库名称: " + name);
                }
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, null);
        }
    }

    /**
     * 测试出库单查询（/stockout/search）返回操作人姓名（createdByName）
     * <p>
     * 出库单创建时无登录态 createdBy=1，查询应解析出用户姓名"超级管理员"
     * </p>
     */
    @Test
    public void testStockOutSearchReturnsOperatorName() {
        Long stockId = null;
        Long outId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            StockOut query = new StockOut();
            query.setOutCode(testOutCode);
            Page<StockOut> page = stockOutService.queryStockOuts(query, null, null, null, null, null, null, null, 0, 10);
            StockOut hit = page.getRecords().stream()
                    .filter(r -> testOutCode.equals(r.getOutCode()))
                    .findFirst().orElse(null);
            if (hit == null) {
                System.err.println("测试失败: 未查询到出库单");
            } else if (!"超级管理员".equals(hit.getCreatedByName())) {
                System.err.println("测试失败: 出库单操作人姓名应为超级管理员, 实际: " + hit.getCreatedByName());
            } else {
                System.out.println("出库单操作人姓名: " + hit.getCreatedByName());
            }
} catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, null);
        }
    }

    /**
     * 测试退库流水携带退库单号（inCode）
     * <p>
     * 退库后，通过 getTransactionsByStockId 查询库存流水，
     * 退库流水应返回 inCode = 退库单号（returnNo）
     * </p>
     */
    @Test
    public void testReturnTransactionsCarryReturnNo() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));
            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();
            System.out.println("退库单号: " + order.getReturnNo());
            // 确认退库后才会生成退库流水
            returnOrderService.confirmReturnOrder(orderId);

            // 查询库存流水，断言退库流水携带退库单号
            List<StockTransactionDto> txs = stockService.getTransactionsByStockId(stockId);
            StockTransactionDto returnTx = txs.stream()
                    .filter(t -> "退库".equals(String.valueOf(t.getTransactionType())))
                    .findFirst().orElse(null);
            if (returnTx == null) {
                System.err.println("测试失败: 未找到退库流水");
            } else if (!order.getReturnNo().equals(returnTx.getInCode())) {
                System.err.println("测试失败: 退库流水 inCode 应为 " + order.getReturnNo() + ", 实际: " + returnTx.getInCode());
            } else {
                System.out.println("退库流水退库单号: " + returnTx.getInCode());
            }
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
            jdbcTemplate.update("DELETE FROM production_plan WHERE plan_number = ?", testPlanNo);
        }
    }

    /**
     * 测试新增退库单直接传已完成：创建即回增库存并生成退库流水
     */
    @Test
    public void testCreateCompletedReturnOrder() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));

            ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
            dto.setOutOrderNo(testOutCode);
            dto.setStatus("已完成");
            ReturnItemRequest item = new ReturnItemRequest();
            item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
            item.setReturnQuantity(new BigDecimal("1.0"));
            dto.setItems(List.of(item));

            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            orderId = order.getId();
            org.junit.jupiter.api.Assertions.assertEquals("已完成", order.getStatus(), "状态应为已完成");
            Stock updated = stockMapper.selectById(stockId);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    updated.getQuantity().compareTo(new BigDecimal("6.0")), "创建即入库，库存应为6.0");
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "return").eq("related_id", orderId));
            org.junit.jupiter.api.Assertions.assertEquals(1, txs.size(), "应生成1条退库流水");
            // 已完成不能重复确认
            Long createdOrderId = orderId;
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.confirmReturnOrder(createdOrderId), "已完成的退库单不能重复确认");
            // 非法状态值拒绝
            ReturnOrderCreateDto invalid = new ReturnOrderCreateDto();
            invalid.setOutOrderNo(testOutCode);
            invalid.setStatus("已取消");
            invalid.setItems(List.of(item));
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.createReturnOrder(invalid), "新增状态仅支持草稿或已完成");
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试取消草稿退库单：不涉及库存，释放可退额度
     */
    @Test
    public void testCancelDraftReturnOrder() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));
            Long createdId = createDraftReturnOrder(new BigDecimal("1.0"));
            orderId = createdId;

            ReturnOrder cancelled = returnOrderService.cancelReturnOrder(orderId);
            org.junit.jupiter.api.Assertions.assertEquals("已取消", cancelled.getStatus(), "状态应为已取消");
            Stock unchanged = stockMapper.selectById(stockId);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    unchanged.getQuantity().compareTo(new BigDecimal("5.0")), "取消草稿不应改变库存");
            // 取消后释放额度：可退数量恢复为3.0
            OutOrderMaterialDto m = returnOrderService.getOutOrderMaterials(testOutCode).get(0);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    m.getAvailableQuantity().compareTo(new BigDecimal("3.0")), "取消草稿后可用数量应为3.0");
            // 已取消的单据不能再次确认
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.confirmReturnOrder(createdId), "已取消的退库单不能确认");
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试取消已完成退库单：回滚库存并写调整流水，释放可退额度
     */
    @Test
    public void testCancelCompletedReturnOrder() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));
            Long createdId = createDraftReturnOrder(new BigDecimal("1.0"));
            orderId = createdId;
            returnOrderService.confirmReturnOrder(orderId);

            // 确认后库存6.0，再取消应回滚为5.0
            ReturnOrder cancelled = returnOrderService.cancelReturnOrder(orderId);
            org.junit.jupiter.api.Assertions.assertEquals("已取消", cancelled.getStatus(), "状态应为已取消");
            Stock rolledBack = stockMapper.selectById(stockId);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    rolledBack.getQuantity().compareTo(new BigDecimal("5.0")), "取消已完成退库后库存应回滚为5.0");

            // 流水：退库 +1.0 与 调整 -1.0 各一条
            List<StockTransaction> txs = stockTransactionMapper.selectList(new QueryWrapper<StockTransaction>()
                    .eq("related_type", "return").eq("related_id", createdId).orderByAsc("transaction_id"));
            org.junit.jupiter.api.Assertions.assertEquals(2, txs.size(), "应有退库与回滚两条流水");
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    txs.get(0).getQuantityChange().compareTo(new BigDecimal("1.0")), "退库流水应为+1.0");
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    txs.get(1).getQuantityChange().compareTo(new BigDecimal("-1.0")), "回滚流水应为-1.0");

            // 取消后释放额度：可退数量恢复为3.0
            OutOrderMaterialDto m = returnOrderService.getOutOrderMaterials(testOutCode).get(0);
            org.junit.jupiter.api.Assertions.assertEquals(0,
                    m.getAvailableQuantity().compareTo(new BigDecimal("3.0")), "取消后可用数量应为3.0");
            // 已取消的单据不能再次确认，也不能重复取消
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.confirmReturnOrder(createdId), "已取消的退库单不能确认");
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.cancelReturnOrder(createdId), "已取消的退库单不能重复取消");
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    /**
     * 测试状态流转校验：已完成不能重复确认，草稿与已完成均可取消
     */
    @Test
    public void testReturnOrderStatusTransition() {
        Long stockId = null;
        Long outId = null;
        Long orderId = null;
        try {
            Stock stock = createStock(new BigDecimal("5.0"));
            stockId = stock.getStockId();
            outId = createStockOut(stock.getStockId(), new BigDecimal("3.0"));
            Long createdId = createDraftReturnOrder(new BigDecimal("1.0"));
            orderId = createdId;

            returnOrderService.confirmReturnOrder(orderId);
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> returnOrderService.confirmReturnOrder(createdId), "已完成的退库单不能重复确认");

            // 已完成的退库单可取消并回滚库存
            ReturnOrder cancelled = returnOrderService.cancelReturnOrder(orderId);
            org.junit.jupiter.api.Assertions.assertEquals("已取消", cancelled.getStatus());
        } catch (Exception e) {
            System.err.println("测试失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            cleanup(stockId, outId, orderId);
        }
    }

    // endregion

    // region 私有工具方法
    // ===================================
    // 私有工具方法
    // ===================================

    /**
     * 创建草稿退库单（测试辅助）
     *
     * @param returnQuantity 退库数量
     * @return 退库单ID
     */
    private Long createDraftReturnOrder(BigDecimal returnQuantity) {
        ReturnOrderCreateDto dto = new ReturnOrderCreateDto();
        dto.setOutOrderNo(testOutCode);
        ReturnItemRequest item = new ReturnItemRequest();
        item.setInventoryKey(TEST_ITEM_CODE + "_" + lastTestInCode);
        item.setReturnQuantity(returnQuantity);
        dto.setItems(List.of(item));
        return returnOrderService.createReturnOrder(dto).getId();
    }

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
        lastTestInCode = "TESTINR" + System.currentTimeMillis();
        stockIn.setInCode(lastTestInCode);
        stockIn.setProdUnitId(warehouseUnitId);
        stockIn.setInDate(LocalDateTime.now());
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
     * 创建测试出库单与出库明细（生产领料出库）
     *
     * @param stockId  库存ID
     * @param quantity 出库数量
     * @return 出库单ID
     */
    private Long createStockOut(Long stockId, BigDecimal quantity) {
        StockOut out = new StockOut();
        out.setOutCode(testOutCode);
        out.setOutType("生产领料出库");
        out.setProdUnitId(warehouseUnitId);
        out.setPlanNumber(testPlanNo);
        out.setOutDate(LocalDateTime.now());
        out.setOutStatus("已出库");
        out.setTotalAmount(new BigDecimal("0.00"));
        stockOutMapper.insert(out);

        StockOutDetail detail = new StockOutDetail();
        detail.setOutId(out.getOutId());
        detail.setProdUnitId(warehouseUnitId);
        detail.setStockId(stockId);
        detail.setItemType("material");
        detail.setItemCode(TEST_ITEM_CODE);
        detail.setItemName(TEST_ITEM_NAME);
        detail.setCategoryName(TEST_CATEGORY);
        detail.setUnitName(TEST_UNIT);
        detail.setBatchNumber(TEST_BATCH);
        detail.setQuantity(quantity);
        detail.setUnitPrice(new BigDecimal("10.00"));
        detail.setAmount(quantity.multiply(new BigDecimal("10.00")));
        stockOutDetailMapper.insert(detail);
        return out.getOutId();
    }

    /**
     * 清理测试数据（物理删除：明细→主表→流水→出库明细→出库单→库存）
     *
     * @param stockId 库存ID（可为null）
     * @param outId   出库单ID（可为null）
     * @param orderId 退库单ID（可为null）
     */
    private void cleanup(Long stockId, Long outId, Long orderId) {
        try {
            if (orderId != null) {
                jdbcTemplate.update("DELETE FROM return_order_detail WHERE return_order_id = ?", orderId);
                jdbcTemplate.update("DELETE FROM return_order WHERE id = ?", orderId);
                jdbcTemplate.update("DELETE FROM stock_transaction WHERE related_type = 'return' AND related_id = ?", orderId);
            }
            if (outId != null) {
                jdbcTemplate.update("DELETE FROM stock_out_detail WHERE out_id = ?", outId);
                jdbcTemplate.update("DELETE FROM stock_out WHERE out_id = ?", outId);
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