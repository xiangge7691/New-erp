package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tonghui.erp.Common.Dto.QualityPages.InspectionTaskDtos;
import com.tonghui.erp.Data.Entity.InspectionTask;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.InspectionTaskMapper;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 检验计划跳过测试（事务回滚，不留下测试数据）
 * <p>
 * 验证：当前环节为检验计划时可跳过且不生成计划记录，任务直接进入取样；
 * 跳过后取样可正常办理；非当前环节或不允许的环节编码不能跳过。
 * </p>
 */
@SpringBootTest
@Transactional
public class InspectionPlanSkipTest {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /** 检验任务服务 */
    @Autowired
    private InspectionTaskService inspectionTaskService;

    /** 工单Mapper */
    @Autowired
    private WorkOrderMapper workOrderMapper;

    /** 检验任务Mapper */
    @Autowired
    private InspectionTaskMapper inspectionTaskMapper;

    // endregion

    // region 跳过检验计划场景
    // ===================================
    // 跳过检验计划场景
    // ===================================

    /**
     * 跳过检验计划：环节记为已跳过并写入原因，不生成计划记录，任务进入取样且取样可继续办理
     */
    @Test
    public void skipPlanShouldAdvanceToSamplingWithoutPlan() {
        WorkOrder workOrder = findWorkOrderWithoutFinishedTask();
        Assumptions.assumeTrue(workOrder != null, "测试库没有可用工单，跳过检验计划跳过测试");

        InspectionTaskDtos.TaskDetail task = createTask(workOrder);
        Long id = task.getId();
        inspectionTaskService.completeRequest(id, requestStep());

        InspectionTaskDtos.TaskDetail afterSkip = inspectionTaskService.skipStep(id, skipPlanStep());

        Assertions.assertEquals("SAMPLING", afterSkip.getCurrentStep(), "跳过检验计划后应进入取样环节");
        Assertions.assertEquals("进行中", afterSkip.getTaskStatus(), "跳过检验计划后任务状态应为进行中");
        Assertions.assertNull(inspectionTaskService.getById(id).getPlanRefId(), "跳过检验计划不应生成计划记录");

        InspectionTaskDtos.StepDetail planStep = findStep(afterSkip, "PLAN");
        Assertions.assertEquals("已跳过", planStep.getStepStatus(), "检验计划环节状态应为已跳过");
        Assertions.assertEquals("该品种直接取样，无需检验计划", planStep.getSkipReason(), "跳过原因应写入步骤");
        Assertions.assertNull(planStep.getRefId(), "跳过的检验计划环节不应关联计划记录");

        // 无计划记录时取样仍可办理，任务继续推进到检验记录
        InspectionTaskDtos.TaskDetail afterSampling = inspectionTaskService.completeSampling(id, samplingStep());
        Assertions.assertEquals("INSPECTION", afterSampling.getCurrentStep(), "取样完成后应进入检验记录环节");
        Assertions.assertNotNull(findStep(afterSampling, "SAMPLING").getRefId(), "取样记录应已创建");
    }

    /**
     * 非当前环节不能跳过：请检环节时跳过检验计划应被拒绝
     */
    @Test
    public void skipPlanBeforeRequestShouldFail() {
        WorkOrder workOrder = findWorkOrderWithoutFinishedTask();
        Assumptions.assumeTrue(workOrder != null, "测试库没有可用工单，跳过检验计划跳过测试");

        InspectionTaskDtos.TaskDetail task = createTask(workOrder);

        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> inspectionTaskService.skipStep(task.getId(), skipPlanStep()));
        Assertions.assertTrue(ex.getMessage().contains("不能办理"), "非当前环节跳过应提示当前环节");
    }

    /**
     * 只允许跳过检验计划/留样/销毁：其他环节编码应被拒绝
     */
    @Test
    public void skipUnsupportedStepShouldFail() {
        WorkOrder workOrder = findWorkOrderWithoutFinishedTask();
        Assumptions.assumeTrue(workOrder != null, "测试库没有可用工单，跳过检验计划跳过测试");

        InspectionTaskDtos.TaskDetail task = createTask(workOrder);
        InspectionTaskDtos.SkipStepRequest skip = new InspectionTaskDtos.SkipStepRequest();
        skip.setStepCode("SAMPLING");
        skip.setReason("测试非法跳过");

        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> inspectionTaskService.skipStep(task.getId(), skip));
        Assertions.assertTrue(ex.getMessage().contains("只允许跳过检验计划、留样或销毁"),
                "不支持的环节编码应被拒绝");
    }

    // endregion

    // region 测试辅助
    // ===================================
    // 测试辅助
    // ===================================

    /**
     * 优先找没有成品检验任务的工单，避免建任务时命中已有任务
     */
    private WorkOrder findWorkOrderWithoutFinishedTask() {
        List<WorkOrder> orders = workOrderMapper.selectList(new QueryWrapper<WorkOrder>().last("LIMIT 100"));
        for (WorkOrder order : orders) {
            String batchNo = order.getBatchNumber() == null ? "" : order.getBatchNumber();
            Long count = inspectionTaskMapper.selectCount(new QueryWrapper<InspectionTask>()
                    .eq("work_order_id", order.getWorkOrderId())
                    .eq("item_category", "成品")
                    .eq("batch_no", batchNo));
            if (count == null || count == 0) {
                return order;
            }
        }
        return null;
    }

    /**
     * 创建一条成品检验任务
     */
    private InspectionTaskDtos.TaskDetail createTask(WorkOrder workOrder) {
        InspectionTaskDtos.CreateTaskRequest create = new InspectionTaskDtos.CreateTaskRequest();
        create.setWorkOrderId(workOrder.getWorkOrderId());
        create.setItemCategory("成品");
        create.setRetentionRequired(1);
        create.setDestructionRequired(0);
        return inspectionTaskService.createTask(create);
    }

    /**
     * 按环节编码查找任务详情中的步骤
     */
    private InspectionTaskDtos.StepDetail findStep(InspectionTaskDtos.TaskDetail detail, String stepCode) {
        return detail.getSteps().stream()
                .filter(step -> stepCode.equals(step.getStepCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("任务详情缺少环节：" + stepCode));
    }

    /**
     * 办理请检请求
     */
    private InspectionTaskDtos.RequestStepRequest requestStep() {
        InspectionTaskDtos.RequestStepRequest request = new InspectionTaskDtos.RequestStepRequest();
        request.setRequester("计划跳过测试");
        request.setRequestDepartment("质量部");
        request.setProcessName("成品检验");
        request.setInspectionItems("性状、鉴别");
        request.setRequestTime(LocalDateTime.now());
        return request;
    }

    /**
     * 跳过检验计划请求
     */
    private InspectionTaskDtos.SkipStepRequest skipPlanStep() {
        InspectionTaskDtos.SkipStepRequest skip = new InspectionTaskDtos.SkipStepRequest();
        skip.setStepCode("PLAN");
        skip.setReason("该品种直接取样，无需检验计划");
        return skip;
    }

    /**
     * 办理取样请求
     */
    private InspectionTaskDtos.SamplingStepRequest samplingStep() {
        InspectionTaskDtos.SamplingStepRequest request = new InspectionTaskDtos.SamplingStepRequest();
        request.setSampler("计划跳过测试");
        request.setSamplingTime(LocalDateTime.now());
        request.setQuantity("10g×3份");
        request.setLocation("测试取样间");
        return request;
    }

    // endregion
}
