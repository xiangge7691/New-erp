package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.QualityPages.BatchContext;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.SamplingRecord;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批次取样记录归属测试
 * <p>
 * 回归「同批号跨品种串单」问题：批号在不同品种间可重复，
 * 批次详情只能返回本工单的取样记录，历史记录按批号匹配时必须同时限定品种。
 * </p>
 */
@SpringBootTest
public class SamplingRecordBatchScopeTest {

    // region 测试依赖
    // ===================================
    // 测试依赖
    // ===================================

    /** 业务服务 */
    @Autowired
    private WorkOrderService workOrderService;

    /** 取样记录服务 */
    @Autowired
    private SamplingRecordService samplingRecordService;

    /** 批次聚合查询服务 */
    @Autowired
    private BatchQueryService batchQueryService;

    /** 制剂数据访问层（取任意制剂构造工单） */
    @Autowired
    private PreparationMapper preparationMapper;

    // endregion

    // region 测试用例
    // ===================================
    // 测试用例
    // ===================================

    /**
     * 同批号不同品种的取样记录不得混入当前批次
     * <p>
     * 构造：本工单取样（带 work_order_id）、本品种历史取样（work_order_id 为空，走批号+品种兜底）、
     * 他品种同批号取样（work_order_id 为空，旧数据形态）。批次详情只应返回前两条。
     * </p>
     */
    @Test
    @Transactional
    public void batchDetailShouldExcludeOtherPreparationSamplings() {
        List<Preparation> preparations = preparationMapper.selectList(null);
        Assumptions.assumeFalse(preparations.isEmpty(), "测试库无制剂数据，跳过批次取样归属测试");
        Preparation preparation = preparations.get(0);

        String batchNo = "BT-SCOPE-" + System.currentTimeMillis();
        WorkOrder workOrder = new WorkOrder();
        workOrder.setWorkOrderCode(workOrderService.generateWorkOrderCode());
        workOrder.setWorkOrderName("取样归属测试工单");
        workOrder.setPreparationId(preparation.getPreparationId());
        workOrder.setBatchNumber(batchNo);
        workOrder.setBatchQty(new BigDecimal("10.000"));
        assertTrue(workOrderService.addWorkOrder(workOrder), "新增测试工单应成功");

        SamplingRecord own = sampling(batchNo, preparation.getPreparationName(), workOrder.getWorkOrderId());
        SamplingRecord legacySamePreparation = sampling(batchNo, preparation.getPreparationName(), null);
        SamplingRecord otherPreparation = sampling(batchNo, "跨品种串单校验品种", null);

        BatchContext ctx = batchQueryService.load(workOrder);
        List<Long> samplingIds = ctx.getSamplings().stream().map(SamplingRecord::getId).toList();
        assertTrue(samplingIds.contains(own.getId()), "本工单取样记录应出现在批次详情");
        assertTrue(samplingIds.contains(legacySamePreparation.getId()),
                "同品种历史取样记录应按批号+品种兜底匹配");
        assertTrue(!samplingIds.contains(otherPreparation.getId()),
                "他品种同批号取样记录不得串入当前批次");
        assertEquals(2, samplingIds.size(), "批次详情只应包含本工单相关的两条取样记录");
    }

    // endregion

    // region 私有辅助方法
    // ===================================
    // 私有辅助方法
    // ===================================

    /**
     * 构造一条成品取样记录
     *
     * @param batchNo      批号
     * @param objectName   被检对象名称（品种名称）
     * @param workOrderId  关联生产任务ID（可为空，模拟历史数据）
     * @return 已保存的取样记录
     */
    private SamplingRecord sampling(String batchNo, String objectName, Long workOrderId) {
        SamplingRecord record = new SamplingRecord();
        record.setSamplingCode(samplingRecordService.generateCode());
        record.setObjectName(objectName);
        record.setItemCategory("成品");
        record.setBatchNo(batchNo);
        record.setSamplingLocation("测试取样间");
        record.setSamplingQuantity("50g×3份");
        record.setSampler("测试人员");
        record.setSamplingTime(LocalDateTime.now());
        record.setWorkOrderId(workOrderId);
        assertTrue(samplingRecordService.save(record), "新增取样记录应成功");
        return record;
    }

    // endregion
}
