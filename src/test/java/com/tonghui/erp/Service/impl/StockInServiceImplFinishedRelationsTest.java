package com.tonghui.erp.Service.impl;

import com.tonghui.erp.Common.utils.FinishedGoodsUnitResolver;
import com.tonghui.erp.Data.Entity.ProductionPlan;
import com.tonghui.erp.Data.Entity.StockIn;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.AcceptanceOrderMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.ProductionPlanMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockInDetailMapper;
import com.tonghui.erp.Data.mapper.StockInMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import com.tonghui.erp.Service.StockService;
import com.tonghui.erp.Service.WorkOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 入库单成品关联信息回填单元测试
 * <p>
 * 使用 Mockito 覆盖按工单回填计划编号/标题与制剂名称的逻辑，不依赖数据库
 * </p>
 */
public class StockInServiceImplFinishedRelationsTest {

    // region 测试依赖
    // ===================================
    // 测试依赖
    // ===================================

    private final StockInMapper stockInMapper = mock(StockInMapper.class);
    private final WorkOrderMapper workOrderMapper = mock(WorkOrderMapper.class);
    private final ProductionPlanMapper productionPlanMapper = mock(ProductionPlanMapper.class);

    /** 被测服务，仅使用工单/计划 Mapper，其余依赖以 Mock 注入 */
    private final StockInServiceImpl service = new StockInServiceImpl(
            stockInMapper,
            mock(StockInDetailMapper.class),
            mock(SequenceServiceImpl.class),
            mock(StockService.class),
            mock(UserMapper.class),
            mock(ProductionUnitMapper.class),
            mock(AcceptanceOrderMapper.class),
            mock(WorkOrderService.class),
            workOrderMapper,
            productionPlanMapper,
            mock(PreparationMapper.class),
            mock(FinishedGoodsUnitResolver.class));

    // endregion

    // region 回填逻辑
    // ===================================
    // 回填逻辑
    // ===================================

    /**
     * 成品入库单字段为空时，按工单与生产计划回填三个字段
     */
    @Test
    void fillFinishedGoodsRelations_backfillsEmptyFields() {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setWorkOrderId(1L);
        workOrder.setPlanId(2L);
        workOrder.setPreparationName("益肺平喘丸");
        ProductionPlan plan = new ProductionPlan();
        plan.setId(2);
        plan.setPlanNumber("Plan202610200001");
        plan.setPlanName("益肺平喘丸7001盒");
        when(workOrderMapper.selectBatchIds(anyCollection())).thenReturn(List.of(workOrder));
        when(productionPlanMapper.selectBatchIds(anyCollection())).thenReturn(List.of(plan));

        StockIn record = new StockIn();
        record.setInType("成品入库");
        record.setWorkOrderId(1L);

        ReflectionTestUtils.invokeMethod(service, "fillFinishedGoodsRelations", List.of(record));

        assertEquals("Plan202610200001", record.getPlanNumber());
        assertEquals("益肺平喘丸7001盒", record.getPlanTitle());
        assertEquals("益肺平喘丸", record.getPreparationName());
    }

    /**
     * 单据已有值时保留原值，不被工单/计划数据覆盖
     */
    @Test
    void fillFinishedGoodsRelations_keepsExistingValues() {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setWorkOrderId(1L);
        workOrder.setPlanId(2L);
        workOrder.setPreparationName("益肺平喘丸");
        ProductionPlan plan = new ProductionPlan();
        plan.setId(2);
        plan.setPlanNumber("Plan202610200001");
        plan.setPlanName("益肺平喘丸7001盒");
        when(workOrderMapper.selectBatchIds(anyCollection())).thenReturn(List.of(workOrder));
        when(productionPlanMapper.selectBatchIds(anyCollection())).thenReturn(List.of(plan));

        StockIn record = new StockIn();
        record.setInType("成品入库");
        record.setWorkOrderId(1L);
        record.setPlanNumber("Plan202611110002");
        record.setPlanTitle("益肺平喘丸7001盒");
        record.setPreparationName("原制剂名称");

        ReflectionTestUtils.invokeMethod(service, "fillFinishedGoodsRelations", List.of(record));

        assertEquals("Plan202611110002", record.getPlanNumber());
        assertEquals("益肺平喘丸7001盒", record.getPlanTitle());
        assertEquals("原制剂名称", record.getPreparationName());
    }

    /**
     * 工单无关联计划时，计划标题回退工单上的计划名称
     */
    @Test
    void fillFinishedGoodsRelations_fallsBackToWorkOrderPlanName() {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setWorkOrderId(1L);
        workOrder.setPlanName("工单计划名称");
        when(workOrderMapper.selectBatchIds(anyCollection())).thenReturn(List.of(workOrder));

        StockIn record = new StockIn();
        record.setInType("成品入库");
        record.setWorkOrderId(1L);

        ReflectionTestUtils.invokeMethod(service, "fillFinishedGoodsRelations", List.of(record));

        assertEquals("工单计划名称", record.getPlanTitle());
        assertEquals(null, record.getPlanNumber());
    }

    /**
     * 非成品入库单不触发工单/计划查询
     */
    @Test
    void fillFinishedGoodsRelations_ignoresOtherInboundTypes() {
        StockIn record = new StockIn();
        record.setInType("采购入库");
        record.setRelatedOrder("YS-20261103-001");

        ReflectionTestUtils.invokeMethod(service, "fillFinishedGoodsRelations", List.of(record));

        verifyNoInteractions(workOrderMapper);
        verifyNoInteractions(productionPlanMapper);
    }

    // endregion
}
