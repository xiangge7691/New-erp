package com.tonghui.erp.Service;

import com.tonghui.erp.Data.Entity.PerformanceCoefficientVersion;
import com.tonghui.erp.Data.Entity.PerformancePersonCoefficient;
import com.tonghui.erp.Data.Entity.PerformanceProcessCoefficient;
import com.tonghui.erp.Data.Entity.PerformanceRecord;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecution;
import com.tonghui.erp.Data.Entity.WorkOrderProcessExecutionParticipant;
import com.tonghui.erp.Data.mapper.PerformanceCoefficientVersionMapper;
import com.tonghui.erp.Data.mapper.PerformancePersonCoefficientMapper;
import com.tonghui.erp.Data.mapper.PerformanceProcessCoefficientMapper;
import com.tonghui.erp.Data.mapper.PerformanceRecordMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessExecutionParticipantMapper;
import com.tonghui.erp.Service.impl.PerformanceGenerationServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 绩效生成单元测试
 */
@ExtendWith(MockitoExtension.class)
class PerformanceGenerationServiceTest {

    @Mock
    private WorkOrderProcessExecutionMapper executionMapper;
    @Mock
    private WorkOrderProcessExecutionParticipantMapper participantMapper;
    @Mock
    private PerformanceRecordMapper recordMapper;
    @Mock
    private PerformanceCoefficientVersionMapper versionMapper;
    @Mock
    private PerformanceProcessCoefficientMapper processCoefficientMapper;
    @Mock
    private PerformancePersonCoefficientMapper personCoefficientMapper;
    @Mock
    private ProcessTypeMapper processTypeMapper;

    @InjectMocks
    private PerformanceGenerationServiceImpl generationService;

    /**
     * 按个人工作时间 × 工序系数 × 人员系数生成绩效工时
     */
    @Test
    void shouldGenerateByWorkHoursAndCoefficients() {
        WorkOrderProcessExecution execution = new WorkOrderProcessExecution();
        execution.setId(10L);
        execution.setWorkOrderId(2L);
        execution.setProcessTypeId(5L);
        execution.setPlanId(3L);
        execution.setPlanBatchId(4L);
        execution.setBatchNo(1);
        execution.setStartTime(LocalDateTime.of(2026, 11, 20, 8, 0));
        execution.setEndTime(LocalDateTime.of(2026, 11, 20, 10, 0));
        when(executionMapper.selectById(10L)).thenReturn(execution);

        WorkOrderProcessExecutionParticipant participant = new WorkOrderProcessExecutionParticipant();
        participant.setExecutionId(10L);
        participant.setPersonnelId(7L);
        participant.setWorkHours(new BigDecimal("1.50"));
        participant.setCompletedQty(new BigDecimal("5"));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L))).thenReturn(List.of(participant));

        PerformanceCoefficientVersion version = new PerformanceCoefficientVersion();
        version.setId(1L);
        version.setVersionNo("V1");
        version.setStatus("生效");
        when(versionMapper.selectOne(any())).thenReturn(version);

        PerformanceProcessCoefficient processCoef = new PerformanceProcessCoefficient();
        processCoef.setCoefficient(new BigDecimal("1.20"));
        when(processCoefficientMapper.selectOne(any())).thenReturn(processCoef);
        PerformancePersonCoefficient personCoef = new PerformancePersonCoefficient();
        personCoef.setCoefficient(new BigDecimal("1.10"));
        when(personCoefficientMapper.selectOne(any())).thenReturn(personCoef);
        when(recordMapper.insert(any())).thenReturn(1);

        int generated = generationService.generateForExecution(10L);

        assertEquals(1, generated);
        ArgumentCaptor<PerformanceRecord> captor = ArgumentCaptor.forClass(PerformanceRecord.class);
        verify(recordMapper).insert(captor.capture());
        PerformanceRecord record = captor.getValue();
        assertEquals(0, new BigDecimal("1.50").compareTo(record.getWorkHours()));
        assertEquals(0, new BigDecimal("1.98").compareTo(record.getPerformanceHoursTotal()));
        assertEquals(0, new BigDecimal("2.00").compareTo(record.getProcessActualHours()));
        assertEquals(java.time.LocalDate.of(2026, 11, 20), record.getPerformanceDate());
        assertEquals("系统生成", record.getSource());
    }

    /**
     * 区间补生成：没有参与人的完工执行记录应跳过，不能阻断其他记录生成
     */
    @Test
    void shouldSkipCompletedExecutionWithoutParticipants() {
        WorkOrderProcessExecution withPerson = new WorkOrderProcessExecution();
        withPerson.setId(10L);
        withPerson.setWorkOrderId(2L);
        withPerson.setStartTime(LocalDateTime.of(2026, 11, 20, 8, 0));
        withPerson.setEndTime(LocalDateTime.of(2026, 11, 20, 10, 0));
        WorkOrderProcessExecution withoutPerson = new WorkOrderProcessExecution();
        withoutPerson.setId(11L);
        withoutPerson.setWorkOrderId(2L);
        withoutPerson.setStartTime(LocalDateTime.of(2026, 11, 20, 8, 0));
        withoutPerson.setEndTime(LocalDateTime.of(2026, 11, 20, 10, 0));
        when(executionMapper.selectList(any())).thenReturn(List.of(withPerson, withoutPerson));

        WorkOrderProcessExecutionParticipant participant = new WorkOrderProcessExecutionParticipant();
        participant.setExecutionId(10L);
        participant.setPersonnelId(7L);
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L, 11L)))
                .thenReturn(List.of(participant));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L)))
                .thenReturn(List.of(participant));

        when(executionMapper.selectById(10L)).thenReturn(withPerson);
        when(recordMapper.insert(any())).thenReturn(1);

        int generated = generationService.generateForRange(
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 20));

        assertEquals(1, generated);
        verify(executionMapper, never()).selectById(11L);
    }

    /**
     * 执行时间修改后再次生成：既有绩效记录同步实际时长、工时与归属日期
     */
    @Test
    void shouldSyncExistingRecordWhenExecutionTimeChanged() {
        WorkOrderProcessExecution execution = executionWithDuration();
        when(executionMapper.selectById(10L)).thenReturn(execution);
        WorkOrderProcessExecutionParticipant participant = participant(new BigDecimal("2.83"));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L))).thenReturn(List.of(participant));

        PerformanceRecord existing = existingRecord();
        when(recordMapper.selectOne(any())).thenReturn(existing);

        int generated = generationService.generateForExecution(10L);

        assertEquals(0, generated);
        ArgumentCaptor<PerformanceRecord> captor = ArgumentCaptor.forClass(PerformanceRecord.class);
        verify(recordMapper).updateById(captor.capture());
        PerformanceRecord synced = captor.getValue();
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getProcessActualHours()));
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getWorkHours()));
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getPerformanceHours()));
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getPerformanceHoursTotal()));
        assertEquals(0, new BigDecimal("30").compareTo(synced.getCompletedQty()));
        assertEquals(LocalDate.of(2026, 12, 9), synced.getPerformanceDate());
        verify(recordMapper, never()).insert(any());
    }

    /**
     * 手工修改过绩效工时的记录：同步实际字段，但保留手工绩效工时
     */
    @Test
    void shouldKeepManualTotalWhenSyncingModifiedRecord() {
        WorkOrderProcessExecution execution = executionWithDuration();
        when(executionMapper.selectById(10L)).thenReturn(execution);
        WorkOrderProcessExecutionParticipant participant = participant(new BigDecimal("2.83"));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L))).thenReturn(List.of(participant));

        PerformanceRecord existing = existingRecord();
        existing.setModifiedStatus(1);
        existing.setPerformanceHoursTotal(new BigDecimal("5.00"));
        when(recordMapper.selectOne(any())).thenReturn(existing);

        generationService.generateForExecution(10L);

        ArgumentCaptor<PerformanceRecord> captor = ArgumentCaptor.forClass(PerformanceRecord.class);
        verify(recordMapper).updateById(captor.capture());
        PerformanceRecord synced = captor.getValue();
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getProcessActualHours()));
        assertEquals(0, new BigDecimal("2.83").compareTo(synced.getWorkHours()));
        assertEquals(0, new BigDecimal("5.00").compareTo(synced.getPerformanceHoursTotal()));
    }

    /**
     * 人员完成数量修改后再次生成：既有绩效记录的完成数量同步为新值
     */
    @Test
    void shouldSyncCompletedQtyWhenParticipantQuantityChanged() {
        WorkOrderProcessExecution execution = executionWithDuration();
        when(executionMapper.selectById(10L)).thenReturn(execution);
        WorkOrderProcessExecutionParticipant participant = participant(new BigDecimal("2.83"));
        participant.setCompletedQty(new BigDecimal("25"));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L))).thenReturn(List.of(participant));

        PerformanceRecord existing = existingRecord();
        existing.setCompletedQty(new BigDecimal("30"));
        when(recordMapper.selectOne(any())).thenReturn(existing);

        generationService.generateForExecution(10L);

        ArgumentCaptor<PerformanceRecord> captor = ArgumentCaptor.forClass(PerformanceRecord.class);
        verify(recordMapper).updateById(captor.capture());
        PerformanceRecord synced = captor.getValue();
        assertEquals(0, new BigDecimal("25").compareTo(synced.getCompletedQty()));
        verify(recordMapper, never()).insert(any());
    }

    /**
     * 快照与最新执行数据一致时不写库（避免查询补生成反复刷新修改时间/修改人）
     */
    @Test
    void shouldNotUpdateWhenSnapshotUnchanged() {
        WorkOrderProcessExecution execution = executionWithDuration();
        when(executionMapper.selectById(10L)).thenReturn(execution);
        WorkOrderProcessExecutionParticipant participant = participant(new BigDecimal("2.83"));
        when(participantMapper.selectByExecutionIdsWithPersonnel(List.of(10L))).thenReturn(List.of(participant));

        PerformanceRecord existing = existingRecord();
        existing.setProcessActualHours(new BigDecimal("2.83"));
        existing.setWorkHours(new BigDecimal("2.83"));
        existing.setPerformanceHours(new BigDecimal("2.83"));
        existing.setPerformanceHoursTotal(new BigDecimal("2.83"));
        when(recordMapper.selectOne(any())).thenReturn(existing);

        int generated = generationService.generateForExecution(10L);

        assertEquals(0, generated);
        verify(recordMapper, never()).updateById(any());
        verify(recordMapper, never()).insert(any());
    }

    /**
     * 构造已完成执行记录：2026-12-09 00:10 ~ 03:00（170 分钟 = 2.83 小时）
     */
    private WorkOrderProcessExecution executionWithDuration() {
        WorkOrderProcessExecution execution = new WorkOrderProcessExecution();
        execution.setId(10L);
        execution.setWorkOrderId(2L);
        execution.setProcessTypeId(5L);
        execution.setStartTime(LocalDateTime.of(2026, 12, 9, 0, 10));
        execution.setEndTime(LocalDateTime.of(2026, 12, 9, 3, 0));
        return execution;
    }

    /**
     * 构造实际参与人
     */
    private WorkOrderProcessExecutionParticipant participant(BigDecimal workHours) {
        WorkOrderProcessExecutionParticipant participant = new WorkOrderProcessExecutionParticipant();
        participant.setExecutionId(10L);
        participant.setPersonnelId(7L);
        participant.setWorkHours(workHours);
        participant.setCompletedQty(new BigDecimal("30"));
        return participant;
    }

    /**
     * 构造首次生成时的绩效快照（0.82 小时）
     */
    private PerformanceRecord existingRecord() {
        PerformanceRecord record = new PerformanceRecord();
        record.setId(94L);
        record.setExecutionId(10L);
        record.setPersonnelId(7L);
        record.setSource("系统生成");
        record.setRecordStatus(1);
        record.setModifiedStatus(0);
        record.setProcessActualHours(new BigDecimal("0.82"));
        record.setWorkHours(new BigDecimal("0.82"));
        record.setPerformanceHours(new BigDecimal("0.82"));
        record.setPerformanceHoursTotal(new BigDecimal("0.82"));
        record.setProcessCoefficient(BigDecimal.ONE);
        record.setPersonCoefficient(BigDecimal.ONE);
        record.setPerformanceDate(LocalDate.of(2026, 12, 9));
        record.setCompletedQty(new BigDecimal("30"));
        return record;
    }
}
