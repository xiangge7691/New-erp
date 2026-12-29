package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.StockInDetail;
import com.tonghui.erp.Data.Entity.StockOut;
import com.tonghui.erp.Data.Entity.StockOutDetail;
import com.tonghui.erp.Common.Dto.Stock.StockTransactionDetailDto;
import com.tonghui.erp.Common.Dto.Stock.StockTransactionDto;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockInDetailMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 库存联动集成测试
 * <p>
 * 覆盖入库确认/取消、出库确认/取消、库存不足回滚等库存联动核心逻辑
 * （对应原数据库触发器的逻辑迁移验证），业务数据事务回滚不污染数据库
 * </p>
 */
@SpringBootTest
public class InventoryFlowTest {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /**
     * 入库单服务
     */
    @Autowired
    private StockInService stockInService;

    /**
     * 出库单服务
     */
    @Autowired
    private StockOutService stockOutService;

    /**
     * 库存服务
     */
    @Autowired
    private StockService stockService;

    /**
     * 库存数据访问层
     */
    @Autowired
    private StockMapper stockMapper;

    /**
     * 生产单位数据访问层
     */
    @Autowired
    private ProductionUnitMapper productionUnitMapper;

    /**
     * 入库单数据访问层
     */
    @Autowired
    private StockInMapper stockInMapper;

    /**
     * 入库单明细数据访问层
     */
    @Autowired
    private StockInDetailMapper stockInDetailMapper;

    /**
     * 数据源（用于执行幂等建表脚本）
     */
    @Autowired
    private DataSource dataSource;

    /**
     * JDBC 模板（用于绕过逻辑删除直接校验数据）
     */
    @Autowired
    private JdbcTemplate jdbcTemplate;

    // endregion

    // region 测试初始化
    // ===================================
    // 测试初始化
    // ===================================

    /**
     * 建表标志位（只执行一次幂等建表脚本）
     */
    private static boolean tablesInitialized = false;

    /**
     * 每个测试前确保验收/库存相关表结构就绪（幂等）
     */
    @BeforeEach
    public void ensureTables() {
        if (tablesInitialized) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("acceptance_create_tables.sql"));
            tablesInitialized = true;
        } catch (Exception e) {
            throw new RuntimeException("初始化表结构失败: " + e.getMessage(), e);
        }
    }

    // endregion

    // region 测试用例
    // ===================================
    // 测试用例
    // ===================================

    /**
     * 测试添加入库单直接生效与取消回滚：添加即入库（库存增加+状态已入库+写流水）→ 取消（库存回滚+写调整流水）
     */
    @Test
    @Transactional
    public void testAddStockInDirectlyEffectiveAndCancel() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        // 创建入库单（含一条明细），添加后直接生效入库
        StockIn stockIn = new StockIn();
        stockIn.setInType("采购入库");
        stockIn.setProdUnitId(prodUnitId);
        stockIn.setInDate(LocalDateTime.now());
        StockInDetail detail = new StockInDetail();
        detail.setItemType("material");
        detail.setItemCode("INV-TEST-001");
        detail.setItemName("联动测试物料");
        detail.setCategoryName("原料");
        detail.setUnitName("kg");
        detail.setBatchNumber("INV-BT-001");
        detail.setQuantity(new BigDecimal("5.000"));
        detail.setUnitPrice(new BigDecimal("10.00"));
        detail.setStockStatus("合格");
        stockInService.addStockIn(stockIn, List.of(detail));
        Long inId = stockIn.getInId();

        // 添加即生效：直接断言库存增加 + 写流水 + 状态已入库
        assertEquals("已入库", stockInService.getStockInById(inId).getInStatus(), "添加后入库单应为已入库状态");
        Stock stock = findStock("INV-TEST-001", prodUnitId, "INV-BT-001");
        assertNotNull(stock, "添加入库后库存批次应存在");
        assertEquals(0, new BigDecimal("5.000").compareTo(stock.getQuantity()), "库存数量应为5");
        List<StockTransactionDto> transactions = stockService.getTransactionsByStockId(stock.getStockId());
        assertEquals(1, transactions.size(), "添加入库后应有1条流水");
        assertEquals("采购入库", String.valueOf(transactions.get(0).getTransactionType()), "流水类型应为采购入库");

        // 取消入库 → 库存回滚：批次保留并置零（不再逻辑删除，便于流水追溯）
        stockInService.cancelStockIn(inId);
        Stock afterCancel = stockMapper.selectById(stock.getStockId());
        assertNotNull(afterCancel, "取消入库后库存批次应保留");
        assertEquals(0, BigDecimal.ZERO.compareTo(afterCancel.getQuantity()), "取消入库后库存数量应为0");
        List<StockTransactionDto> afterCancelTxs = stockService.getTransactionsByStockId(stock.getStockId());
        assertEquals(2, afterCancelTxs.size(), "取消入库后应有2条流水（入库+调整）");
        assertTrue(afterCancelTxs.stream().anyMatch(t -> "调整".equals(String.valueOf(t.getTransactionType()))),
                "取消入库后应包含调整类型流水");
    }

    /**
     * 测试添加出库单直接生效与取消恢复：添加即出库（库存扣减+写流水）→ 取消（库存恢复）
     */
    @Test
    @Transactional
    public void testAddStockOutDirectlyEffectiveAndCancel() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        // 先入库建立库存（数量10）
        Stock stock = buildStock("INV-TEST-002", prodUnitId, "INV-BT-002", new BigDecimal("10.000"));
        Long stockId = stock.getStockId();

        // 创建出库单（出库数量4），添加后直接生效出库
        StockOut stockOut = new StockOut();
        stockOut.setOutType("生产领料出库");
        stockOut.setProdUnitId(prodUnitId);
        stockOut.setOutDate(LocalDateTime.now());
        StockOutDetail outDetail = new StockOutDetail();
        outDetail.setStockId(stockId);
        outDetail.setItemCode("INV-TEST-002");
        outDetail.setItemName("联动测试物料2");
        outDetail.setCategoryName("原料");
        outDetail.setUnitName("kg");
        outDetail.setBatchNumber("INV-BT-002");
        outDetail.setQuantity(new BigDecimal("4.000"));
        stockOutService.addStockOut(stockOut, List.of(outDetail));
        Long outId = stockOut.getOutId();

        // 添加即生效：直接断言库存扣减 + 写流水 + 状态已出库
        assertEquals("已出库", stockOutService.getStockOutById(outId).getOutStatus(), "添加后出库单应为已出库状态");
        Stock afterConfirm = stockMapper.selectById(stockId);
        assertNotNull(afterConfirm, "出库后库存批次应存在");
        assertEquals(0, new BigDecimal("6.000").compareTo(afterConfirm.getQuantity()), "出库后库存应为6");
        List<StockTransactionDto> transactions = stockService.getTransactionsByStockId(stockId);
        assertEquals(1, transactions.size(), "出库后应有1条流水");
        assertTrue(new BigDecimal("-4.000").compareTo(
                (BigDecimal) transactions.get(0).getQuantityChange()) == 0, "流水数量变化应为-4");

        // 取消出库 → 库存恢复
        stockOutService.cancelStockOut(outId);
        Stock afterCancel = stockMapper.selectById(stockId);
        assertNotNull(afterCancel, "取消出库后库存批次应存在");
        assertEquals(0, new BigDecimal("10.000").compareTo(afterCancel.getQuantity()), "取消出库后库存应恢复为10");
        List<StockTransactionDto> afterCancelTxs = stockService.getTransactionsByStockId(stockId);
        assertEquals(2, afterCancelTxs.size(), "取消出库后应有2条流水（出库+调整）");
        assertTrue(afterCancelTxs.stream().anyMatch(t -> "调整".equals(String.valueOf(t.getTransactionType()))),
                "取消出库后应包含调整类型流水");
    }

    /**
     * 测试出库库存不足时整体回滚（原子性）：
     * 添加出库单直接抛"库存不足"异常，且出库单、明细、库存均不落库
     * <p>不使用测试事务，直接验证 Service 独立事务的回滚效果，结尾手动清理测试数据</p>
     */
    @Test
    public void testOutboundInsufficientStockRollback() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        // 建立库存（数量3）
        Stock stock = buildStock("INV-TEST-003", prodUnitId, "INV-BT-003", new BigDecimal("3.000"));
        try {
            // 创建出库单（出库数量100，远超库存），添加时应直接抛库存不足异常
            StockOut stockOut = new StockOut();
            stockOut.setOutType("销售出库");
            stockOut.setProdUnitId(prodUnitId);
            stockOut.setOutDate(LocalDateTime.now());
            StockOutDetail outDetail = new StockOutDetail();
            outDetail.setStockId(stock.getStockId());
            outDetail.setItemCode("INV-TEST-003");
            outDetail.setItemName("联动测试物料3");
            outDetail.setCategoryName("原料");
            outDetail.setUnitName("kg");
            outDetail.setBatchNumber("INV-BT-003");
            outDetail.setQuantity(new BigDecimal("100.000"));
            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> stockOutService.addStockOut(stockOut, List.of(outDetail)));
            assertTrue(ex.getMessage().contains("库存不足"), "异常信息应提示库存不足");

            // 原子性校验：库存保持不变 + 出库单未落库
            Stock after = stockMapper.selectById(stock.getStockId());
            assertNotNull(after);
            assertEquals(0, new BigDecimal("3.000").compareTo(after.getQuantity()), "库存不足时库存应保持不变");
            assertNull(stockOutService.getStockOutByCode(stockOut.getOutCode()), "库存不足时出库单据应整体回滚");
        } finally {
            // 清理测试数据（出库单已回滚无需清理，仅清理直插的库存批次）
            stockMapper.deleteById(stock.getStockId());
        }
    }

    /**
     * 测试出库清零后保留库存批次，且按批次仍可查到历史出入库流水：
     * 入库5 → 全部出库 → 库存行保留（quantity=0、is_deleted=0）、
     * 默认库存列表不展示、按批次查流水可查到入库+出库两条
     */
    @Test
    @Transactional
    public void testOutboundToZeroKeepsStockAndHistory() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        String itemCode = "INV-TEST-ZERO";
        String batchNumber = "INV-BT-ZERO-" + System.currentTimeMillis();

        // 1. 入库5
        StockIn stockIn = new StockIn();
        stockIn.setInType("采购入库");
        stockIn.setProdUnitId(prodUnitId);
        stockIn.setInDate(LocalDateTime.now());
        StockInDetail inDetail = new StockInDetail();
        inDetail.setItemType("material");
        inDetail.setItemCode(itemCode);
        inDetail.setItemName("零库存保留测试物料");
        inDetail.setCategoryName("原料");
        inDetail.setUnitName("kg");
        inDetail.setBatchNumber(batchNumber);
        inDetail.setQuantity(new BigDecimal("5.000"));
        inDetail.setUnitPrice(new BigDecimal("10.00"));
        inDetail.setStockStatus("合格");
        stockInService.addStockIn(stockIn, List.of(inDetail));

        Stock stock = findStock(itemCode, prodUnitId, batchNumber);
        assertNotNull(stock, "入库后应生成库存批次");

        // 2. 全部出库
        StockOut stockOut = new StockOut();
        stockOut.setOutType("销售出库");
        stockOut.setProdUnitId(prodUnitId);
        stockOut.setOutDate(LocalDateTime.now());
        StockOutDetail outDetail = new StockOutDetail();
        outDetail.setStockId(stock.getStockId());
        outDetail.setItemCode(itemCode);
        outDetail.setItemName("零库存保留测试物料");
        outDetail.setCategoryName("原料");
        outDetail.setUnitName("kg");
        outDetail.setBatchNumber(batchNumber);
        outDetail.setQuantity(new BigDecimal("5.000"));
        stockOutService.addStockOut(stockOut, List.of(outDetail));

        // 3. 库存行保留并置零
        Stock after = stockMapper.selectById(stock.getStockId());
        assertNotNull(after, "出库清零后库存批次应保留");
        assertEquals(0, BigDecimal.ZERO.compareTo(after.getQuantity()), "出库清零后数量应为0");
        Integer deletedFlag = jdbcTemplate.queryForObject(
                "SELECT is_deleted FROM stock WHERE stock_id = ?", Integer.class, stock.getStockId());
        assertEquals(0, deletedFlag, "出库清零后 is_deleted 应为0");

        // 4. 默认库存列表不展示零库存批次
        Stock condition = new Stock();
        condition.setItemCode(itemCode);
        Page<Stock> page = stockService.queryStocks(condition, null, 0, 20);
        assertTrue(page.getRecords().stream()
                        .noneMatch(s -> stock.getStockId().equals(s.getStockId())),
                "零库存批次不应出现在默认库存列表");

        // 5. 按批次查流水仍能查到历史出入库
        List<StockTransactionDetailDto> history =
                stockService.getTransactionDetailsByBatch(batchNumber, null, itemCode);
        assertEquals(2, history.size(), "应能查到入库+出库两条流水");
        assertTrue(history.stream().anyMatch(t -> "采购入库".equals(t.getTransactionType())),
                "应包含入库流水");
        assertTrue(history.stream().anyMatch(t -> "销售出库".equals(t.getTransactionType())),
                "应包含出库流水");
    }

    /**
     * 测试新增入库单时同物料同批号的重复明细被合并：
     * 两条明细（数量3×10、数量2×12）→ 入库明细只剩一条（数量5、金额54、单价取首行10），
     * 库存数量5，且只写入一条入库流水
     */
    @Test
    @Transactional
    public void testAddStockInMergesSameMaterialBatchDetails() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        String itemCode = "INV-MERGE-001";
        String batchNumber = "INV-MERGE-BT-" + System.currentTimeMillis();
        StockIn stockIn = buildStockIn(prodUnitId);
        StockInDetail first = buildInDetail(itemCode, batchNumber, prodUnitId, "3", "10");
        StockInDetail second = buildInDetail(itemCode, batchNumber, prodUnitId, "2", "12");

        stockInService.addStockIn(stockIn, List.of(first, second));

        // 明细合并为一条：数量累加、金额累加、单价保留首行
        List<StockInDetail> details = stockInService.getStockInDetailsByStockInId(stockIn.getInId());
        assertEquals(1, details.size(), "同物料同批号明细应合并为一条");
        assertEquals(0, new BigDecimal("5").compareTo(details.get(0).getQuantity()), "合并后数量应为5");
        assertEquals(0, new BigDecimal("54").compareTo(details.get(0).getAmount()), "合并后金额应为54");
        assertEquals(0, new BigDecimal("10").compareTo(details.get(0).getUnitPrice()), "单价应保留首行");

        // 库存与流水口径一致：库存5，仅一条入库流水
        Stock stock = findStock(itemCode, prodUnitId, batchNumber);
        assertNotNull(stock, "合并后应生成库存批次");
        assertEquals(0, new BigDecimal("5").compareTo(stock.getQuantity()), "库存数量应为5");
        assertEquals(1, stockService.getTransactionsByStockId(stock.getStockId()).size(),
                "合并后应只写入一条入库流水");
    }

    /**
     * 测试取消入库按入库单ID精确定位库存批次：
     * 同一物料同一批号来自两张入库单（5、7）→ 取消第二张只回滚第二张，第一张库存保持5
     */
    @Test
    @Transactional
    public void testCancelStockInTargetsOwnInboundBatch() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        String itemCode = "INV-MERGE-002";
        String batchNumber = "INV-MERGE-BT2-" + System.currentTimeMillis();
        StockIn first = buildStockIn(prodUnitId);
        stockInService.addStockIn(first, List.of(buildInDetail(itemCode, batchNumber, prodUnitId, "5", "10")));
        StockIn second = buildStockIn(prodUnitId);
        stockInService.addStockIn(second, List.of(buildInDetail(itemCode, batchNumber, prodUnitId, "7", "10")));

        // 两张入库单同物料同批号应各自保留一条库存批次
        List<Stock> stocks = stockMapper.selectList(new QueryWrapper<Stock>()
                .eq("item_code", itemCode)
                .eq("prod_unit_id", prodUnitId)
                .eq("batch_number", batchNumber));
        assertEquals(2, stocks.size(), "不同入库单的同物料同批号应各自保留库存批次");

        // 取消第二张入库单：只回滚第二张（必须重新查询，避免使用取消前的内存快照）
        stockInService.cancelStockIn(second.getInId());
        Stock secondStock = stocks.stream()
                .filter(s -> second.getInId().equals(s.getStockInId()))
                .map(s -> stockMapper.selectById(s.getStockId()))
                .findFirst().orElse(null);
        Stock firstStock = stocks.stream()
                .filter(s -> first.getInId().equals(s.getStockInId()))
                .map(s -> stockMapper.selectById(s.getStockId()))
                .findFirst().orElse(null);
        assertNotNull(secondStock, "应能找到第二张入库单对应的库存批次");
        assertNotNull(firstStock, "应能找到第一张入库单对应的库存批次");
        assertEquals(0, BigDecimal.ZERO.compareTo(secondStock.getQuantity()), "取消后第二张入库单库存应为0");
        assertEquals(0, new BigDecimal("5").compareTo(firstStock.getQuantity()), "第一张入库单库存应保持为5");
    }

    /**
     * 测试单条追加明细与库中已有明细合并：
     * 已入库3后追加同物料同批号2 → 明细仍为一条、数量5
     */
    @Test
    @Transactional
    public void testAddStockInDetailMergesExistingDetail() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        String itemCode = "INV-MERGE-003";
        String batchNumber = "INV-MERGE-BT3-" + System.currentTimeMillis();
        StockIn stockIn = buildStockIn(prodUnitId);
        stockInService.addStockIn(stockIn, List.of(buildInDetail(itemCode, batchNumber, prodUnitId, "3", "10")));

        // 追加同物料同批号明细，应累加到已有明细而非新增重复行
        StockInDetail extra = buildInDetail(itemCode, batchNumber, prodUnitId, "2", "10");
        extra.setInId(stockIn.getInId());
        stockInService.addStockInDetail(extra);

        List<StockInDetail> details = stockInService.getStockInDetailsByStockInId(stockIn.getInId());
        assertEquals(1, details.size(), "追加同物料同批号明细应合并到已有明细");
        assertEquals(0, new BigDecimal("5").compareTo(details.get(0).getQuantity()), "合并后明细数量应为5");
    }

    /**
     * 测试通过部分更新把草稿入库单状态改为已入库时联动库存：
     * 草稿→已入库应真正入账（生成库存批次+入库流水），已入库→已取消应回滚库存，非法流转应拒绝
     */
    @Test
    @Transactional
    public void testPartialUpdateStatusToInboundAppliesInventory() {
        Long prodUnitId = findAnyProdUnitId();
        if (prodUnitId == null) {
            System.out.println("无生产单位数据，跳过该测试");
            return;
        }

        String itemCode = "INV-STATUS-001";
        String batchNumber = "INV-STATUS-BT-" + System.currentTimeMillis();

        // 构造草稿入库单（模拟验收/待扫码生成的草稿，此时无库存与流水）
        StockIn stockIn = buildStockIn(prodUnitId);
        stockIn.setInCode("TESTINC-STATUS-" + System.currentTimeMillis());
        stockIn.setInStatus("草稿");
        stockInMapper.insert(stockIn);
        StockInDetail detail = buildInDetail(itemCode, batchNumber, prodUnitId, "5", "10");
        detail.setInId(stockIn.getInId());
        stockInDetailMapper.insert(detail);

        // 非已入库→已入库：应联动库存入账
        StockIn statusUpdate = new StockIn();
        statusUpdate.setInId(stockIn.getInId());
        statusUpdate.setInStatus("已入库");
        stockInService.partialUpdateStockIn(statusUpdate);

        assertEquals("已入库", stockInMapper.selectById(stockIn.getInId()).getInStatus(),
                "状态应更新为已入库");
        Stock stock = findStock(itemCode, prodUnitId, batchNumber);
        assertNotNull(stock, "状态改为已入库后应生成库存批次");
        assertEquals(0, new BigDecimal("5").compareTo(stock.getQuantity()), "库存数量应为5");
        assertEquals(stockIn.getInId(), stock.getStockInId(), "库存批次应关联该入库单");
        assertEquals(1, stockService.getTransactionsByStockId(stock.getStockId()).size(),
                "状态改为已入库后应写入一条入库流水");

        // 已入库期间禁止直接改为其他状态
        StockIn illegalUpdate = new StockIn();
        illegalUpdate.setInId(stockIn.getInId());
        illegalUpdate.setInStatus("草稿");
        assertThrows(RuntimeException.class, () -> stockInService.partialUpdateStockIn(illegalUpdate),
                "已入库的入库单不能直接改为草稿");

        // 已入库→已取消：应回滚库存并写调整流水
        StockIn cancelUpdate = new StockIn();
        cancelUpdate.setInId(stockIn.getInId());
        cancelUpdate.setInStatus("已取消");
        stockInService.partialUpdateStockIn(cancelUpdate);

        assertEquals("已取消", stockInMapper.selectById(stockIn.getInId()).getInStatus(),
                "状态应更新为已取消");
        Stock afterCancel = stockMapper.selectById(stock.getStockId());
        assertEquals(0, BigDecimal.ZERO.compareTo(afterCancel.getQuantity()),
                "取消后库存数量应回滚为0");
        assertEquals(2, stockService.getTransactionsByStockId(stock.getStockId()).size(),
                "取消后应有入库与调整两条流水");

        // 已取消的入库单不能恢复为已入库
        StockIn restoreUpdate = new StockIn();
        restoreUpdate.setInId(stockIn.getInId());
        restoreUpdate.setInStatus("已入库");
        assertThrows(RuntimeException.class, () -> stockInService.partialUpdateStockIn(restoreUpdate),
                "已取消的入库单不能恢复为已入库");
    }

    // endregion

    // region 私有工具方法
    // ===================================
    // 私有工具方法
    // ===================================

    /**
     * 查询任意一个生产单位ID（仓库），无数据时返回null
     *
     * @return 生产单位ID
     */
    private Long findAnyProdUnitId() {
        try {
            List<ProductionUnit> units = productionUnitMapper.selectList(null);
            return units.isEmpty() ? null : units.get(0).getProdUnitId();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 按 物料编码+仓库+批号 查询库存批次
     */
    private Stock findStock(String itemCode, Long prodUnitId, String batchNumber) {
        return stockMapper.selectOne(new QueryWrapper<Stock>()
                .eq("item_code", itemCode)
                .eq("prod_unit_id", prodUnitId)
                .eq("batch_number", batchNumber));
    }

    /**
     * 直接插入一个库存批次（供出库测试使用）
     */
    private Stock buildStock(String itemCode, Long prodUnitId, String batchNumber, BigDecimal quantity) {
        Stock stock = new Stock();
        stock.setProdUnitId(prodUnitId);
        stock.setItemType("material");
        stock.setItemCode(itemCode);
        stock.setItemName("联动测试物料");
        stock.setCategoryName("原料");
        stock.setUnitName("kg");
        stock.setBatchNumber(batchNumber);
        stock.setQuantity(quantity);
        stock.setUnitPrice(new BigDecimal("10.00"));
        stock.setStockStatus("合格");
        stockMapper.insert(stock);
        return stock;
    }

    /**
     * 构建待入库的入库单主表
     *
     * @param prodUnitId 仓库ID
     * @return 入库单
     */
    private StockIn buildStockIn(Long prodUnitId) {
        StockIn stockIn = new StockIn();
        stockIn.setInType("采购入库");
        stockIn.setProdUnitId(prodUnitId);
        stockIn.setInDate(LocalDateTime.now());
        return stockIn;
    }

    /**
     * 构建入库明细
     *
     * @param itemCode    物料编码
     * @param batchNumber 批号
     * @param prodUnitId  仓库ID
     * @param quantity    数量
     * @param unitPrice   单价
     * @return 入库明细
     */
    private StockInDetail buildInDetail(String itemCode, String batchNumber, Long prodUnitId,
                                        String quantity, String unitPrice) {
        StockInDetail detail = new StockInDetail();
        detail.setItemType("material");
        detail.setItemCode(itemCode);
        detail.setItemName("合并测试物料");
        detail.setCategoryName("原料");
        detail.setUnitName("kg");
        detail.setBatchNumber(batchNumber);
        detail.setProdUnitId(prodUnitId);
        detail.setQuantity(new BigDecimal(quantity));
        detail.setUnitPrice(new BigDecimal(unitPrice));
        // 与前端提交口径一致：金额 = 数量 × 单价
        detail.setAmount(detail.getQuantity().multiply(detail.getUnitPrice()));
        detail.setStockStatus("合格");
        return detail;
    }

    // endregion
}
