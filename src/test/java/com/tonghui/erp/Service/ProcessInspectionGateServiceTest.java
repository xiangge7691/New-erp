package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Production.InspectionGateDto;
import com.tonghui.erp.Data.Entity.InspectionRecord;
import com.tonghui.erp.Data.Entity.InspectionRequest;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;
import com.tonghui.erp.Data.mapper.InspectionRecordMapper;
import com.tonghui.erp.Data.mapper.InspectionRequestMapper;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.PreparationProcessTemplateMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.RoomInfoMapper;
import com.tonghui.erp.Data.mapper.UnitMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessPlanMapper;
import com.tonghui.erp.Service.impl.ProcessInspectionGateServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 生产工序中间品请检门禁单元测试（完成后触发口径）
 * <p>覆盖：未配置门禁、受控工序未完成、未请检、检验中、检验合格、不合格最新任务优先、
 * 批量同时完成受控工序与下道工序时的预览判定。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProcessInspectionGateServiceTest {

    @Mock
    private WorkOrderProcessPlanMapper planMapper;
    @Mock
    private WorkOrderProcessExecutionMapper executionMapper;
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
    private PreparationProcessTemplateMapper templateMapper;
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
     * 受控工序尚未完成：本工序为 NOT_COMPLETED（不提醒不阻断），下道工序不受门禁阻断
     */
    @Test
    void shouldNotRemindOrBlockWhenGateProcessNotCompleted() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 0), plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(
                execution(2, false)));

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_COMPLETED, own.getStatus());
        assertEquals(Boolean.FALSE, own.getRequired());
        assertEquals(Boolean.TRUE, own.getPassed());
        assertEquals(Boolean.FALSE, own.getRequestable());

        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUIRED, downstream.getStatus());
        assertTrue(downstream.getPassed());

        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 2));
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 3L, 3));
    }

    /**
     * 受控工序存在未完成的批次执行行：整体视为未完成
     */
    @Test
    void shouldTreatGateProcessIncompleteWhenAnyExecutionUnfinished() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(
                execution(2, true), execution(2, false)));

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_COMPLETED, own.getStatus());
        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUIRED, downstream.getStatus());
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 3));
    }

    /**
     * 受控工序已完成但未请检：本工序提醒请检，下道工序阻断
     */
    @Test
    void shouldRemindGateProcessAndBlockDownstreamWhenNotRequested() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 0), plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        when(taskMapper.selectList(any())).thenReturn(List.of());

        // 受控工序自身：提醒请检
        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, own.getStatus());
        assertEquals(Boolean.TRUE, own.getRequired());
        assertEquals(Boolean.FALSE, own.getPassed());
        assertEquals(Boolean.TRUE, own.getRequestable());
        assertTrue(own.getMessage().contains("已完成，请发起中间品请检"));

        // 下道工序：阻断
        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, downstream.getStatus());
        assertEquals(Boolean.TRUE, downstream.getRequired());
        assertEquals(Boolean.FALSE, downstream.getPassed());
        assertTrue(downstream.getMessage().contains("前置工序"));
        assertTrue(downstream.getMessage().contains("执行本工序"));

        // 受控工序自身执行/完工不被自身门禁阻断
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 2));
        // 下道工序阻断
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 3L, 3));
        assertTrue(ex.getMessage().contains("前置工序"));
    }

    /**
     * 已有请检但尚无合格结论（待检/检验中）：本工序提醒、下道工序阻断且不可重复请检
     */
    @Test
    void shouldBlockWhenInspectionTesting() {
        when(planMapper.selectList(any())).thenReturn(List.of(plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        InspectionTask task = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(requestMapper.selectBatchIds(any())).thenReturn(List.of(request(31L, "RW-001")));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(21L, "JY-001", "待检")));

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_TESTING, own.getStatus());
        assertEquals(Boolean.FALSE, own.getPassed());
        assertEquals(Boolean.FALSE, own.getRequestable());
        assertEquals("RW-001", own.getRequestCode());
        assertTrue(own.getMessage().contains("检验中"));

        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_TESTING, downstream.getStatus());
        assertFalse(downstream.getPassed());
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 3));
    }

    /**
     * 检验合格：受控工序及下道工序放行
     */
    @Test
    void shouldPassWhenConclusionQualified() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        InspectionTask task = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(21L, "JY-001", "合格")));

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_PASSED, own.getStatus());
        assertTrue(own.getPassed());
        assertEquals("JY-001", own.getInspectionCode());
        assertEquals("合格", own.getConclusion());

        Map<Integer, InspectionGateDto> all = gateService.evaluateByStepOrder(100L);
        assertTrue(all.get(3).getPassed());
        assertEquals(ProcessInspectionGateServiceImpl.GATE_PASSED, all.get(3).getStatus());
        assertTrue(all.get(3).getMessage().contains("检验合格"));

        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 2));
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 2L, 3));
    }

    /**
     * 检验不合格：阻断且可重新请检；重新请检以最近一次任务为准
     */
    @Test
    void shouldBlockWhenConclusionFailedAndUseLatestTask() {
        when(planMapper.selectList(any())).thenReturn(List.of(plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        // 任务按 ID 倒序返回：最新一次（12）不合格，历史（11）合格
        InspectionTask latest = task(12L, 2, 22L, 32L, "RW-002");
        InspectionTask older = task(11L, 2, 21L, 31L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(latest, older));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(22L, "JY-002", "不合格"),
                record(21L, "JY-001", "合格")));

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_FAILED, own.getStatus());
        assertEquals(Boolean.FALSE, own.getPassed());
        assertEquals(Boolean.TRUE, own.getRequestable());
        assertEquals("JY-002", own.getInspectionCode());
        assertTrue(own.getMessage().contains("不合格"));

        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_FAILED, downstream.getStatus());
        assertFalse(downstream.getPassed());
        assertTrue(downstream.getMessage().contains("重新请检"));
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 3));
    }

    /**
     * 批量保存预览：数据库尚未标记受控工序完成，但本次保存将完成 A 并开始下游 T，应阻断 T
     */
    @Test
    void shouldBlockDownstreamWithPreviewCompletedGateStep() {
        when(planMapper.selectList(any())).thenReturn(List.of(plan(2L, 2, 1), plan(3L, 3, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, false)));
        when(taskMapper.selectList(any())).thenReturn(List.of());
        when(processTypeMapper.selectBatchIds(any())).thenReturn(List.of());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 2L, 3, Set.of(2)));
        assertTrue(ex.getMessage().contains("前置工序"));
    }

    /**
     * 草稿状态排产同样参与门禁判定（实际生产以工序执行记录为准）
     */
    @Test
    void shouldEvaluateGateForDraftStatusPlan() {
        WorkOrderProcessPlan draftGate = plan(2L, 2, 1);
        draftGate.setStatus("草稿");
        WorkOrderProcessPlan draftNext = plan(3L, 3, 0);
        draftNext.setStatus("草稿");
        when(planMapper.selectList(any())).thenReturn(List.of(draftGate, draftNext));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        when(taskMapper.selectList(any())).thenReturn(List.of());

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, own.getStatus());
        assertEquals(Boolean.TRUE, own.getRequestable());

        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, downstream.getStatus());
        assertFalse(downstream.getPassed());
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 3L, 3));
    }


    /**
     * 模板当前开启门禁但排产快照未同步时，以模板配置为准
     */
    @Test
    void shouldUseCurrentTemplateGateConfigOverStaleSnapshot() {
        WorkOrderProcessPlan gatePlan = plan(2L, 2, 0);
        gatePlan.setTemplateId(303L);
        when(planMapper.selectList(any())).thenReturn(List.of(gatePlan, plan(3L, 3, 0)));
        PreparationProcessTemplate template = new PreparationProcessTemplate();
        template.setTemplateId(303L);
        template.setRequireIntermediateInspection(1);
        when(templateMapper.selectBatchIds(any())).thenReturn(List.of(template));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(2, true)));
        when(taskMapper.selectList(any())).thenReturn(List.of());

        InspectionGateDto own = gateService.evaluate(100L, 2);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, own.getStatus());
        assertEquals(Boolean.TRUE, own.getRequestable());
        InspectionGateDto downstream = gateService.evaluate(100L, 3);
        assertFalse(downstream.getPassed());
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 3L, 3));
    }

    /**
     * 第 1、3 道同时设为受控工序：第 1 道合格后，第 3 道完成后应提醒请检并阻断第 4 道
     */
    @Test
    void shouldSupportMultipleGatesOnStepsOneAndThree() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 1), plan(2L, 2, 0), plan(3L, 3, 1), plan(4L, 4, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(
                execution(1, true), execution(2, true), execution(3, true)));
        InspectionTask step1Task = task(21L, 1, 31L, 41L, "RW-001");
        when(taskMapper.selectList(any())).thenReturn(List.of(step1Task));
        when(recordMapper.selectBatchIds(any())).thenReturn(List.of(
                record(31L, "JY-001", "合格")));
        when(requestMapper.selectBatchIds(any())).thenReturn(List.of());

        Map<Integer, InspectionGateDto> all = gateService.evaluateByStepOrder(100L);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_PASSED, all.get(1).getStatus());
        assertTrue(all.get(2).getPassed());
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, all.get(3).getStatus());
        assertEquals(Boolean.TRUE, all.get(3).getRequestable());
        assertTrue(all.get(3).getMessage().contains("工序【"));
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, all.get(4).getStatus());
        assertEquals(3, all.get(4).getStepOrder());
        assertFalse(all.get(4).getPassed());
        assertTrue(all.get(4).getMessage().contains("前置工序"));
        assertThrows(IllegalArgumentException.class,
                () -> gateService.assertPassed(100L, 4L, 4));
        // 第 3 道自身执行/完工不受自身门禁阻断
        assertDoesNotThrow(() -> gateService.assertPassed(100L, 3L, 3));
    }

    /**
     * 受控工序自身状态评估不受前序阻断影响：第 3 道未完成时自身仍为 NOT_COMPLETED
     */
    @Test
    void shouldEvaluateOwnGateStatusIndependently() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, 1, 1), plan(2L, 2, 0), plan(3L, 3, 1), plan(4L, 4, 0)));
        when(executionMapper.selectList(any())).thenReturn(List.of(execution(1, true), execution(3, false)));
        when(taskMapper.selectList(any())).thenReturn(List.of());

        InspectionGateDto own = gateService.evaluateGateOwnStatus(100L, 3L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_COMPLETED, own.getStatus());
        assertEquals(3, own.getStepOrder());
        // 页面展示时第 3 道仍被第 1 道阻断
        InspectionGateDto display = gateService.evaluate(100L, 3);
        assertEquals(ProcessInspectionGateServiceImpl.GATE_NOT_REQUESTED, display.getStatus());
        assertEquals(1, display.getStepOrder());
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
     * 构造工序执行记录
     */
    private WorkOrderProcessExecution execution(int stepOrder, boolean completed) {
        WorkOrderProcessExecution execution = new WorkOrderProcessExecution();
        execution.setId((long) stepOrder);
        execution.setWorkOrderId(100L);
        execution.setStepOrder(stepOrder);
        execution.setStartTime(LocalDateTime.now().minusHours(1));
        if (completed) {
            execution.setEndTime(LocalDateTime.now());
        }
        return execution;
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
    private InspectionRequest request(Long id, String code) {
        InspectionRequest request = new InspectionRequest();
        request.setId(id);
        request.setInspectionCode(code);
        return request;
    }

    // endregion
}
