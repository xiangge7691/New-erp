package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Pda.PdaStockRecordDto;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.StockOut;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.StockOutMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PDA 仓储作业记录过滤测试
 * <p>
 * 作业记录仅展示 PDA 整单确认的入库/出库单据（confirm_by、confirm_time 非空），
 * PC 端新增/确认的单据（确认字段为空）不得出现在作业记录中；业务数据在事务结束后自动回滚
 * </p>
 */
@SpringBootTest
public class PdaStockServiceListRecordsTest {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /**
     * PDA 仓储服务
     */
    @Autowired
    private PdaStockService pdaStockService;

    /**
     * 入库主表数据访问层
     */
    @Autowired
    private StockInMapper stockInMapper;

    /**
     * 出库主表数据访问层
     */
    @Autowired
    private StockOutMapper stockOutMapper;

    /**
     * 生产单位数据访问层（取有效仓库ID满足外键约束）
     */
    @Autowired
    private ProductionUnitMapper productionUnitMapper;

    // endregion

    // region 测试用例
    // ===================================
    // 测试用例
    // ===================================

    /**
     * 作业记录只返回 PDA 确认的入库/出库单据，排除 PC 端单据
     */
    @Test
    @Transactional
    public void testListRecordsOnlyPdaConfirmed() {
        String prefix = "TEST-PDA-LR-" + System.nanoTime();
        LocalDateTime now = LocalDateTime.now();

        // 取一个已存在的生产单位作为仓库；测试库为空时临时造一个（事务回滚）
        List<ProductionUnit> units = productionUnitMapper.selectList(null);
        Long prodUnitId;
        if (units.isEmpty()) {
            ProductionUnit unit = new ProductionUnit();
            unit.setProdUnitCode(prefix + "-UNIT");
            unit.setProdUnitName("测试仓库");
            unit.setIsDeleted(0);
            productionUnitMapper.insert(unit);
            prodUnitId = unit.getProdUnitId();
        } else {
            prodUnitId = units.get(0).getProdUnitId();
        }

        // PC 入库：已入库但无 PDA 确认字段
        StockIn pcIn = new StockIn();
        pcIn.setInCode(prefix + "-IN-PC");
        pcIn.setInType("采购入库");
        pcIn.setProdUnitId(prodUnitId);
        pcIn.setInDate(now);
        pcIn.setInStatus("已入库");
        pcIn.setScanStatus("已入库");
        pcIn.setIsDeleted(0);
        stockInMapper.insert(pcIn);

        // PDA 入库：PDA 整单确认写入确认字段
        StockIn pdaIn = new StockIn();
        pdaIn.setInCode(prefix + "-IN-PDA");
        pdaIn.setInType("采购入库");
        pdaIn.setProdUnitId(prodUnitId);
        pdaIn.setInDate(now);
        pdaIn.setInStatus("已入库");
        pdaIn.setScanStatus("已入库");
        pdaIn.setConfirmBy(1L);
        pdaIn.setConfirmTime(now);
        pdaIn.setConfirmDeviceNo("PDA-TEST");
        pdaIn.setIsDeleted(0);
        stockInMapper.insert(pdaIn);

        // PC 出库：已出库但无 PDA 确认字段
        StockOut pcOut = new StockOut();
        pcOut.setOutCode(prefix + "-OUT-PC");
        pcOut.setOutType("生产领料出库");
        pcOut.setProdUnitId(prodUnitId);
        pcOut.setOutDate(now);
        pcOut.setOutStatus("已出库");
        pcOut.setScanStatus("已扫码");
        pcOut.setIsDeleted(0);
        stockOutMapper.insert(pcOut);

        // PDA 出库：PDA 整单确认写入确认字段
        StockOut pdaOut = new StockOut();
        pdaOut.setOutCode(prefix + "-OUT-PDA");
        pdaOut.setOutType("生产领料出库");
        pdaOut.setProdUnitId(prodUnitId);
        pdaOut.setOutDate(now);
        pdaOut.setOutStatus("已出库");
        pdaOut.setScanStatus("已出库");
        pdaOut.setConfirmBy(1L);
        pdaOut.setConfirmTime(now);
        pdaOut.setConfirmDeviceNo("PDA-TEST");
        pdaOut.setIsDeleted(0);
        stockOutMapper.insert(pdaOut);

        List<PdaStockRecordDto> records = pdaStockService.listRecords(prefix, null, null, null, null);
        List<String> docCodes = records.stream().map(PdaStockRecordDto::getDocCode).toList();

        assertTrue(docCodes.contains(prefix + "-IN-PDA"), "PDA 确认的入库单应出现在作业记录中");
        assertTrue(docCodes.contains(prefix + "-OUT-PDA"), "PDA 确认的出库单应出现在作业记录中");
        assertFalse(docCodes.contains(prefix + "-IN-PC"), "PC 入库单不应出现在作业记录中");
        assertFalse(docCodes.contains(prefix + "-OUT-PC"), "PC 出库单不应出现在作业记录中");
    }

    // endregion
}
