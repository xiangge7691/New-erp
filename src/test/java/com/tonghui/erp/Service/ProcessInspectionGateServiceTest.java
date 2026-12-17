package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;
import com.tonghui.erp.Data.mapper.InspectionRecordMapper;
import com.tonghui.erp.Data.mapper.InspectionRequestMapper;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.RoomInfoMapper;
import com.tonghui.erp.Data.mapper.UnitMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessPlanMapper;
import com.tonghui.erp.Service.impl.ProcessInspectionGateServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 生产工序中间品请检门禁单元测试
 * <p>覆盖：未配置门禁、未请检、检验中、检验合格放行、不合格阻断、最近一次任务优先与后续工序连带阻断</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProcessInspectionGateServiceTest {

    @Mock
    private WorkOrderProcessPlanMapper planMapper;
    @Mock
    private InspectionTaskMapper taskMapper;
    @Mock
    private InspectionRequestMapper requestMapper;
    @Mock
    private InspectionRecordMapper recordMapper;
    @Mock
    private ProcessTypeMapper processTypeMapper;
    @Mock
    private RoomInfoMapper roomInfoMapper;
    @Mock
    private PreparationMapper preparationMapper;
    @Mock
    private UnitMapper unitMapper;
    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private ProcessInspectionGateServiceImpl gateService;

    /**
     * 未配置受控工序：任何工序均为无需门禁
     */
    @Test
    void shouldReturnNotRequiredWhenNoGateConfigured() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 0), plan(2L, 2, 0)));
        InspectionGateDto gate = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUIRED, gate.getStatus());
        assertTrue(gate.getPassed());
        assertFalse(gate.getRequired());
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 2));
    }

    /**
     * 受控工序未请检：本身及后续工序均不可执行
     */
    @Test
    void shouldBlockWhenGateNotRequested() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 0), plan(2L, 2, 1), plan(3L, 3, 0)));
        when(taskMapper.selectList(any())).thenReturn(List.of());

        // 受控工序之前的工序不受影响
        InspectionGateDto before = gateService.evaluate(100L, 1);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUIRED, before.getStatus());
        assertTrue(before.getPassed());

        // 受控工序本身阻断
        InspectionGateDto gate = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, gate.getStatus());
        assertFalse(gate.getPassed());
        assertTrue(gate.getMessage().contains("尚未请检"));

        // 后续工序连带阻断
        InspectionGateDto after = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, after.getStatus());
        assertFalse(after.getPassed());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 2));
        assertTrue(ex.getMessage().contains("中间品请检"));
    }

    /**
     * 已有请检但尚无合格结论（待检/检验中）：阻断
     */
    @Test
    void shouldBlockWhenInspectionTesting() {
        when(planMapper.selectList(any())).thenReturn(List.of(plan(2L, 2, 1)));
        InspectionTask task = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(requestMapper.selectBatchIds(any())).thenReturn(List.of(request(31L, "RW-001")));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(21L, "JY-001", "待检")));

        InspectionGateDto gate = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_TESTING, gate.getStatus());
        assertFalse(gate.getPassed());
        assertEquals("RW-001", gate.getRequestCode());
        assertTrue(gate.getMessage().contains("检验中"));
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 2));
    }

    /**
     * 检验合格：受控工序及后续工序放行
     */
    @Test
    void shouldPassWhenConclusionQualified() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(2L, 2, 1), plan(3L, 3, 0)));
        InspectionTask task = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(21L, "JY-001", "合格")));

        InspectionGateDto gate = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_PASSED, gate.getStatus());
        assertTrue(gate.getPassed());
        assertEquals("JY-001", gate.getInspectionCode());
        assertEquals("合格", gate.getConclusion());

        // 后续工序同样放行
        Map<Integer, InspectionGateDto> all = gateService.evaluateByStepOrder(100L);
        assertTrue(all.get(3).getPassed());
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 2));
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 3L, 3));
    }

    /**
     * 检验不合格：阻断；重新请检以最近一次任务为准
     */
    @Test
    void shouldBlockWhenConclusionFailedAndUseLatestTask() {
        when(planMapper.selectList(any())).thenReturn(List.of(plan(2L, 2, 1)));
        // 任务按 ID 倒序返回：最新一次（12）不合格，历史（11）合格
        InspectionTask latest = task(12L, 2, 22L, 32L, "RW-002");
        InspectionTask older = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(latest, older));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(22L, "JY-002", "不合格"),
                record(21L, "JY-001", "合格")));

        InspectionGateDto gate = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_FAILED, gate.getStatus());
        assertFalse(gate.getPassed());
        assertEquals("JY-002", gate.getInspectionCode());
        assertTrue(gate.getMessage().contains("不合格"));
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 2));
    }

    // region 测试数据构造

    /**
     * 构造排产工序计划
     */
    private WorkOrderProcessPlan plan(Long processTypeId, int stepOrder, int requireGate) {
        WorkOrderProcessPlan plan = new WorkOrderProcessPlan();
        plan.setId((long) stepOrder);
        plan.setWorkOrderId(100L);
        plan.setProcessTypeId(processTypeId);
        plan.setStepOrder(stepOrder);
        plan.setStatus("已保存");
        plan.setRequireIntermediateInspection(requireGate);
        return plan;
    }

    /**
     * 构造中间产品检验任务
     */
    private InspectionTask task(Long id, int stepOrder, Long recordId, Long requestId, String taskCode) {
        InspectionTask task = new InspectionTask();
        task.setId(id);
        task.setWorkOrderId(100L);
        task.setItemCategory("中间产品");
        task.setStepOrder(stepOrder);
        task.setInspectionRefId(recordId);
        task.setRequestRefId(requestId);
        task.setTaskCode(taskCode);
        task.setTaskStatus("进行中");
        return task;
    }

    /**
     * 构造检验记录
     */
    private InspectionRecord record(Long id, String code, String conclusion) {
        InspectionRecord record = new InspectionRecord();
        record.setId(id);
        record.setInspectionCode(code);
        record.setConclusion(conclusion);
        return record;
    }

    /**
     * 构造请检单
     */
    private com.tonghui.erp.Data.Entity.InspectionRequest request(Long id, String code) {
        com.tonghui.erp.Data.Entity.InspectionRequest request =
                new com.tonghui.erp.Data.Entity.InspectionRequest();
        request.setId(id);
        request.setInspectionCode(code);
        return request;
    }

    // endregion
}
