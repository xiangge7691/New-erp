package com.tonghui.erp.Common.utils;

import com.tonghui.erp.Data.Entity.WorkOrder;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工单状态策略测试
 * <p>
 * 验证“成品入库即生产完成”的口径：已入库及其后续的已归档计入完成且在产为 false；
 * 审核放行与成品入库按时间先后推导——放行后自动入库（入库时间取放行时间）应推进为已入库，
 * 先入库后放行则保持已放行；异常/不合格/作废为终止状态。
 * </p>
 */
public class WorkOrderStatusPolicyTest {

    /**
     * 已入库、已放行、已归档、历史已完成 → 生产完成
     */
    @Test
    public void testProductionDoneStatuses() {
        assertTrue(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.INBOUND), "已入库应为生产完成");
        assertTrue(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.RELEASED), "已放行应为生产完成");
        assertTrue(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.ARCHIVED), "已归档应为生产完成");
        assertTrue(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.COMPLETED), "已完成应为生产完成");
    }

    /**
     * 入库前状态 → 生产未完成
     */
    @Test
    public void testProductionNotDoneBeforeInbound() {
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.PENDING), "待生产不应为生产完成");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.PRODUCING), "生产中不应为生产完成");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.PRODUCED), "已生产不应为生产完成");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.INSPECTING), "检验中不应为生产完成");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.INSPECTED), "已检验不应为生产完成");
    }

    /**
     * 成品入库后不再计入在产
     */
    @Test
    public void testNotRunningAfterInbound() {
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.INBOUND), "已入库不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.RELEASED), "已放行不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.ARCHIVED), "已归档不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.COMPLETED), "已完成不应计入在产");
    }

    /**
     * 入库前状态仍计入在产
     */
    @Test
    public void testRunningBeforeInbound() {
        assertTrue(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.PENDING), "待生产应计入在产");
        assertTrue(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.PRODUCING), "生产中应计入在产");
        assertTrue(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.PRODUCED), "已生产应计入在产");
        assertTrue(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.INSPECTING), "检验中应计入在产");
        assertTrue(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.INSPECTED), "已检验应计入在产");
    }

    /**
     * 异常/不合格/作废为终止状态，不计入在产
     */
    @Test
    public void testTerminalStatusesNotRunning() {
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.ABNORMAL), "异常不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.UNQUALIFIED), "不合格不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isRunning(WorkOrderStatusPolicy.VOIDED), "作废不应计入在产");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(WorkOrderStatusPolicy.ABNORMAL), "异常不应为生产完成");
    }

    /**
     * 状态为空时按在产兜底
     */
    @Test
    public void testNullStatusRunning() {
        assertTrue(WorkOrderStatusPolicy.isRunning(null), "状态为空应兜底为在产");
        assertFalse(WorkOrderStatusPolicy.isProductionDone(null), "状态为空不应为生产完成");
    }

    /**
     * 审核放行与成品入库按时间先后推导：
     * 先入库后放行 → 已放行；放行后自动入库（时间相等）→ 已入库；仅入库 → 已入库
     */
    @Test
    public void testResolveReleaseAndInboundByTime() {
        LocalDateTime inbound = LocalDateTime.of(2026, 10, 20, 0, 0);
        LocalDateTime release = LocalDateTime.of(2026, 10, 21, 9, 0);
        assertEquals(WorkOrderStatusPolicy.RELEASED,
                WorkOrderStatusPolicy.resolve(null, null, null, null, null, release, inbound),
                "放行时间晚于入库时间时应为已放行");
        assertEquals(WorkOrderStatusPolicy.INBOUND,
                WorkOrderStatusPolicy.resolve(null, null, null, null, null, release, release),
                "放行后自动入库（入库时间取放行时间）时应推进为已入库");
        assertEquals(WorkOrderStatusPolicy.INBOUND,
                WorkOrderStatusPolicy.resolve(null, null, null, null, null, release, release.plusHours(1)),
                "入库时间晚于放行时间时应为已入库");
        assertEquals(WorkOrderStatusPolicy.INBOUND,
                WorkOrderStatusPolicy.resolve(null, null, null, null, null, null, inbound),
                "仅入库时应为已入库");
    }

    /**
     * 库内状态滞后于日期字段时，按推导结果纠正（含已放行→已入库）
     */
    @Test
    public void testEffectiveStatusPrefersLaterStatus() {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setCurrentStatus(WorkOrderStatusPolicy.INBOUND);
        workOrder.setInboundTime(LocalDateTime.of(2026, 10, 20, 0, 0));
        workOrder.setAuditReleaseTime(LocalDateTime.of(2026, 10, 21, 9, 0));
        assertEquals(WorkOrderStatusPolicy.RELEASED, WorkOrderStatusPolicy.effectiveStatus(workOrder),
                "已审核放行但库内仍为已入库时，应展示已放行");
    }

    /**
     * 放行后自动入库但库内状态仍为已放行时，按日期推导纠正为已入库
     */
    @Test
    public void testEffectiveStatusCorrectsReleasedToInbound() {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setCurrentStatus(WorkOrderStatusPolicy.RELEASED);
        LocalDateTime release = LocalDateTime.of(2026, 10, 21, 9, 0);
        workOrder.setAuditReleaseTime(release);
        workOrder.setInboundTime(release);
        assertEquals(WorkOrderStatusPolicy.INBOUND, WorkOrderStatusPolicy.effectiveStatus(workOrder),
                "放行后自动入库完成时，应展示已入库");
    }
}
