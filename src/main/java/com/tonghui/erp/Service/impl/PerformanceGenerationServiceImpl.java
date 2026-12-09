package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tonghui.erp.Common.Constants.ProcessExecutionStatus;
import com.tonghui.erp.Data.Entity.PerformanceCoefficientVersion;
import com.tonghui.erp.Data.Entity.PerformancePersonCoefficient;
import com.tonghui.erp.Data.Entity.PerformanceProcessCoefficient;
import com.tonghui.erp.Data.Entity.PerformanceRecord;
import com.tonghui.erp.Data.Entity.ProcessType;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecutionParticipant;
import com.tonghui.erp.Data.mapper.PerformanceCoefficientVersionMapper;
import com.tonghui.erp.Data.mapper.PerformancePersonCoefficientMapper;
import com.tonghui.erp.Data.mapper.PerformanceProcessCoefficientMapper;
import com.tonghui.erp.Data.mapper.PerformanceRecordMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionParticipantMapper;
import com.tonghui.erp.Service.PerformanceGenerationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 绩效生成服务实现类
 */
@Service
public class PerformanceGenerationServiceImpl implements PerformanceGenerationService {

    /** 日志记录器 */
    private static final Logger log = LoggerFactory.getLogger(PerformanceGenerationServiceImpl.class);

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /** 工序执行 Mapper */
    @Autowired
    private WorkOrderProcessExecutionMapper executionMapper;

    /** 实际参与人 Mapper */
    @Autowired
    private WorkOrderProcessExecutionParticipantMapper participantMapper;

    /** 绩效记录 Mapper */
    @Autowired
    private PerformanceRecordMapper recordMapper;

    /** 系数版本 Mapper */
    @Autowired
    private PerformanceCoefficientVersionMapper versionMapper;

    /** 版本内工序系数 Mapper */
    @Autowired
    private PerformanceProcessCoefficientMapper processCoefficientMapper;

    /** 版本内人员系数 Mapper */
    @Autowired
    private PerformancePersonCoefficientMapper personCoefficientMapper;

    /** 工序类型 Mapper */
    @Autowired
    private ProcessTypeMapper processTypeMapper;

    // endregion

    // region 生成
    // ===================================
    // 生成
    // ===================================

    /**
     * 按工序执行记录与实际参与人生成个人绩效记录
     * <p>
     * 记录已存在时不再跳过，而是按最新执行数据同步实际快照：
     * 已完工的执行记录仍可在 PC 批量保存中修改实际起止（未锁定行），参与人工时随之重算，
     * 绩效记录的工序实际时长、个人工时与绩效工时必须跟随，否则列表上「实际起止」与
     * 「工序实际时长」对不上。手工修改过绩效工时的记录保留手工结果。
     * 快照值未变化时不写库，避免绩效查询按区间补生成时反复刷新修改时间/修改人。
     * </p>
     *
     * @param executionId 工序执行记录ID
     * @return 新生成的记录数（同步既有记录不计入）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int generateForExecution(Long executionId) {
        WorkOrderProcessExecution execution = executionMapper.selectById(executionId);
        if (execution == null || execution.getStartTime() == null || execution.getEndTime() == null) {
            return 0;
        }
        List<WorkOrderProcessExecutionParticipant> participants =
                participantMapper.selectByExecutionIdsWithPersonnel(List.of(executionId));
        if (CollectionUtils.isEmpty(participants)) {
            return 0;
        }
        BigDecimal processActualHours = durationHours(execution);
        PerformanceCoefficientVersion version = null;
        int generated = 0;
        for (WorkOrderProcessExecutionParticipant participant : participants) {
            if (participant.getPersonnelId() == null) {
                continue;
            }
            BigDecimal workHours = participant.getWorkHours() == null
                    || participant.getWorkHours().compareTo(BigDecimal.ZERO) <= 0
                    ? processActualHours : participant.getWorkHours();
            PerformanceRecord existing = recordMapper.selectOne(new LambdaQueryWrapper<PerformanceRecord>()
                    .eq(PerformanceRecord::getExecutionId, executionId)
                    .eq(PerformanceRecord::getPersonnelId, participant.getPersonnelId())
                    .last("LIMIT 1"));
            if (existing != null) {
                syncExistingSnapshot(existing, execution, participant, processActualHours, workHours);
                continue;
            }
            if (version == null) {
                version = activeVersion();
            }
            BigDecimal processCoef = processCoefficient(version, execution.getProcessTypeId());
            BigDecimal personCoef = personCoefficient(version, participant.getPersonnelId());

            PerformanceRecord record = new PerformanceRecord();
            record.setPersonnelId(participant.getPersonnelId());
            record.setWorkOrderId(execution.getWorkOrderId());
            record.setProcessTypeId(execution.getProcessTypeId());
            record.setPlanId(execution.getPlanId());
            record.setPlanBatchId(execution.getPlanBatchId());
            record.setExecutionId(executionId);
            record.setBatchNo(execution.getBatchNo());
            record.setPerformanceDate(execution.getEndTime().toLocalDate());
            record.setProcessActualHours(processActualHours);
            record.setWorkHours(scale2(workHours));
            record.setPerformanceHours(scale2(workHours));
            record.setProcessCoefficient(processCoef);
            record.setPersonCoefficient(personCoef);
            record.setCoefficientVersionId(version == null ? null : version.getId());
            record.setCalcMode("按系数计算");
            record.setPerformanceHoursTotal(scale2(workHours.multiply(processCoef).multiply(personCoef)));
            record.setCompletedQty(participant.getCompletedQty());
            record.setSource("系统生成");
            record.setModifiedStatus(0);
            record.setRecordStatus(1);
            record.setIsDeleted(0);
            record.setVersion(0);
            recordMapper.insert(record);
            generated++;
        }
        return generated;
    }

    /**
     * 用最新执行数据同步既有绩效记录的实际快照
     * <p>
     * 系统生成记录同步工序实际时长、个人工时、绩效工时、归属日期与完成数量；
     * 未手工修改过绩效工时的记录按已存储的系数快照重算绩效工时，手工修改过的保留手工结果；
     * 手动添加记录只同步工序实际时长，不覆盖其手工工时口径。作废记录不参与同步。
     * </p>
     *
     * @param record             既有绩效记录
     * @param execution          工序执行记录（已完成）
     * @param participant        实际参与人
     * @param processActualHours 工序实际时长（小时）
     * @param workHours          个人工作时间（小时）
     */
    private void syncExistingSnapshot(PerformanceRecord record, WorkOrderProcessExecution execution,
                                      WorkOrderProcessExecutionParticipant participant,
                                      BigDecimal processActualHours, BigDecimal workHours) {
        if (Integer.valueOf(0).equals(record.getRecordStatus())) {
            return;
        }
        boolean changed = false;
        BigDecimal newProcessHours = scale2(processActualHours);
        if (differs(record.getProcessActualHours(), newProcessHours)) {
            record.setProcessActualHours(newProcessHours);
            changed = true;
        }
        if ("系统生成".equals(record.getSource())) {
            BigDecimal newWorkHours = scale2(workHours);
            if (differs(record.getWorkHours(), newWorkHours)) {
                record.setWorkHours(newWorkHours);
                changed = true;
            }
            if (differs(record.getPerformanceHours(), newWorkHours)) {
                record.setPerformanceHours(newWorkHours);
                changed = true;
            }
            LocalDate actualDate = execution.getEndTime().toLocalDate();
            if (!Objects.equals(record.getPerformanceDate(), actualDate)) {
                record.setPerformanceDate(actualDate);
                changed = true;
            }
            if (participant.getCompletedQty() != null
                    && differs(record.getCompletedQty(), participant.getCompletedQty())) {
                record.setCompletedQty(participant.getCompletedQty());
                changed = true;
            }
            if (!Integer.valueOf(1).equals(record.getModifiedStatus())) {
                BigDecimal newTotal = scale2(workHours
                        .multiply(coefficientOrOne(record.getProcessCoefficient()))
                        .multiply(coefficientOrOne(record.getPersonCoefficient())));
                if (differs(record.getPerformanceHoursTotal(), newTotal)) {
                    record.setPerformanceHoursTotal(newTotal);
                    changed = true;
                }
            }
        }
        if (changed) {
            recordMapper.updateById(record);
        }
    }

    /**
     * 比较两个工时/金额是否不同（忽略小数位差异）
     *
     * @param left  原值
     * @param right 新值
     * @return 是否不同
     */
    private boolean differs(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return !Objects.equals(left, right);
        }
        return left.compareTo(right) != 0;
    }

    /**
     * 系数为空按 1 处理
     *
     * @param coefficient 系数
     * @return 可参与计算的系数
     */
    private BigDecimal coefficientOrOne(BigDecimal coefficient) {
        return coefficient == null ? BigDecimal.ONE : coefficient;
    }

    private BigDecimal durationHours(WorkOrderProcessExecution execution) {
        long minutes = Duration.between(execution.getStartTime(), execution.getEndTime()).toMinutes();
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    /**
     * 按完工日期区间补生成绩效记录
     * <p>历史执行记录（PDA 结束打点、实际生产保存、未走完工锁定的旧数据）不会在完工时生成绩效，
     * 这里按结束时间扫描已完成的执行记录逐条补生成；已有记录的执行记录由
     * {@link #generateForExecution(Long)} 自动跳过，因此可重复调用。</p>
     *
     * @param from 完工日期起（可为空）
     * @param to   完工日期止（可为空）
     * @return 新生成的记录数
     */
    @Override
    public int generateForRange(LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return 0;
        }
        LambdaQueryWrapper<WorkOrderProcessExecution> wrapper = new LambdaQueryWrapper<>();
        wrapper.isNotNull(WorkOrderProcessExecution::getStartTime)
                .isNotNull(WorkOrderProcessExecution::getEndTime)
                .eq(WorkOrderProcessExecution::getStatus, ProcessExecutionStatus.COMPLETED);
        if (from != null) {
            wrapper.ge(WorkOrderProcessExecution::getEndTime, from.atStartOfDay());
        }
        if (to != null) {
            wrapper.lt(WorkOrderProcessExecution::getEndTime, to.plusDays(1).atStartOfDay());
        }
        List<Long> executionIds = executionMapper.selectList(wrapper).stream()
                .map(WorkOrderProcessExecution::getId).toList();
        if (executionIds.isEmpty()) {
            return 0;
        }
        // 已完工但没有参与人的执行记录无法归属到人，先批量挑出来并汇总告警，避免静默漏数据
        Set<Long> withParticipant = participantMapper
                .selectByExecutionIdsWithPersonnel(executionIds).stream()
                .map(WorkOrderProcessExecutionParticipant::getExecutionId)
                .collect(Collectors.toSet());
        int generated = 0;
        int skippedNoParticipant = 0;
        List<Long> skippedSamples = new ArrayList<>();
        for (Long executionId : executionIds) {
            if (!withParticipant.contains(executionId)) {
                skippedNoParticipant++;
                if (skippedSamples.size() < 10) {
                    skippedSamples.add(executionId);
                }
                continue;
            }
            try {
                generated += generateForExecution(executionId);
            } catch (DuplicateKeyException ex) {
                // 并发补生成时唯一索引（执行记录+人员）冲突，说明记录已存在，跳过即可
            }
        }
        if (skippedNoParticipant > 0) {
            log.warn("绩效补生成：区间 {} ~ {} 内有 {} 条已完工工序执行记录未登记参与人，已跳过（示例 executionId：{}）",
                    from, to, skippedNoParticipant, skippedSamples);
        }
        return generated;
    }

    private PerformanceCoefficientVersion activeVersion() {
        return versionMapper.selectOne(new LambdaQueryWrapper<PerformanceCoefficientVersion>()
                .eq(PerformanceCoefficientVersion::getStatus, "生效")
                .orderByDesc(PerformanceCoefficientVersion::getId).last("LIMIT 1"));
    }

    private BigDecimal processCoefficient(PerformanceCoefficientVersion version, Long processTypeId) {
        if (processTypeId == null) {
            return BigDecimal.ONE;
        }
        if (version != null) {
            PerformanceProcessCoefficient entity = processCoefficientMapper.selectOne(
                    new LambdaQueryWrapper<PerformanceProcessCoefficient>()
                            .eq(PerformanceProcessCoefficient::getVersionId, version.getId())
                            .eq(PerformanceProcessCoefficient::getProcessTypeId, processTypeId));
            if (entity != null && entity.getCoefficient() != null) {
                return entity.getCoefficient();
            }
        }
        ProcessType type = processTypeMapper.selectById(processTypeId);
        return type != null && type.getCoefficient() != null ? type.getCoefficient() : BigDecimal.ONE;
    }

    private BigDecimal personCoefficient(PerformanceCoefficientVersion version, Long personnelId) {
        if (personnelId == null) {
            return BigDecimal.ONE;
        }
        if (version != null) {
            PerformancePersonCoefficient entity = personCoefficientMapper.selectOne(
                    new LambdaQueryWrapper<PerformancePersonCoefficient>()
                            .eq(PerformancePersonCoefficient::getVersionId, version.getId())
                            .eq(PerformancePersonCoefficient::getPersonnelId, personnelId));
            if (entity != null && entity.getCoefficient() != null) {
                return entity.getCoefficient();
            }
        }
        return BigDecimal.ONE;
    }

    private BigDecimal scale2(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    // endregion
}
