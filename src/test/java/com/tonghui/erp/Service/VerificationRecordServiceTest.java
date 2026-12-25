package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tonghui.erp.Common.utils.SoftDeleteCleanHelper;
import com.tonghui.erp.Data.Entity.VerificationRecord;
import com.tonghui.erp.Data.mapper.VerificationRecordMapper;
import com.tonghui.erp.Service.impl.VerificationRecordServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证记录业务规则单元测试
 * <p>
 * 覆盖验证管理原型的状态、验证周期、下次验证日期推算、逾期标识与验证编号唯一性规则。
 * </p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VerificationRecordServiceTest {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /** 验证记录 Mapper */
    @Mock
    private VerificationRecordMapper verificationRecordMapper;

    /** 软删除清理工具 */
    @Mock
    private SoftDeleteCleanHelper softDeleteCleanHelper;

    /** 待测服务 */
    @InjectMocks
    private VerificationRecordServiceImpl verificationRecordService;

    // endregion

    // region 测试准备
    // ===================================
    // 测试准备
    // ===================================

    /**
     * 初始化实体表信息：LambdaUpdateWrapper 需要 MyBatis-Plus 的列缓存
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, VerificationRecord.class);
    }

    /**
     * 将 Mapper 注入 ServiceImpl 的 baseMapper，并准备默认桩
     */
    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(verificationRecordService, "baseMapper", verificationRecordMapper);
        when(verificationRecordMapper.selectList(any())).thenReturn(List.of());
        when(verificationRecordMapper.selectOne(any())).thenReturn(null);
        when(verificationRecordMapper.selectOne(any(), anyBoolean())).thenReturn(null);
        when(verificationRecordMapper.insert(any())).thenAnswer(invocation -> {
            VerificationRecord inserted = invocation.getArgument(0);
            inserted.setId(1L);
            return 1;
        });
        when(verificationRecordMapper.updateById(any())).thenReturn(1);
        when(verificationRecordMapper.update(any(), any())).thenReturn(1);
    }

    // endregion

    // region 测试用例
    // ===================================
    // 测试用例
    // ===================================

    /**
     * 新增未传状态时默认「计划」，下次验证日期清空，执行日期早于今天时标记逾期
     */
    @Test
    void shouldDefaultToPlanAndClearNextVerifyDateWhenCreate() {
        VerificationRecord record = validRecord();
        record.setExecuteDate(toDate(LocalDate.now().minusDays(1)));
        record.setNextVerifyDate(toDate(LocalDate.now().plusMonths(6)));
        record.setVerifyCycle(12);

        assertTrue(verificationRecordService.addVerificationRecord(record));

        assertEquals("计划", record.getVerificationStatus(), "未传状态应默认计划");
        assertNull(record.getNextVerifyDate(), "计划状态下次验证日期应清空");
        assertTrue(Boolean.TRUE.equals(record.getOverdue()), "计划状态且执行日期早于今天应标记逾期");
        assertNotNull(record.getId(), "保存后应回填主键");
    }

    /**
     * 状态为「完成」且未手动填写下次验证日期时，按 执行日期 + 验证周期(月) 自动推算（月末自动收敛）
     */
    @Test
    void shouldComputeNextVerifyDateWhenCompleted() {
        VerificationRecord record = validRecord();
        record.setExecuteDate(toDate(LocalDate.of(2026, 1, 31)));
        record.setVerifyCycle(1);
        record.setVerificationStatus("完成");

        assertTrue(verificationRecordService.addVerificationRecord(record));

        assertEquals(LocalDate.of(2026, 2, 28), toLocalDate(record.getNextVerifyDate()),
                "完成状态应按执行日期 + 周期（月）推算下次验证日期");
        assertFalse(Boolean.TRUE.equals(record.getOverdue()), "完成状态不标记逾期");
    }

    /**
     * 状态为「完成」时前端手动填写的下次验证日期优先保留
     */
    @Test
    void shouldKeepManualNextVerifyDateWhenCompleted() {
        VerificationRecord record = validRecord();
        record.setExecuteDate(toDate(LocalDate.of(2026, 1, 1)));
        record.setVerifyCycle(12);
        record.setVerificationStatus("完成");
        LocalDate manualNext = LocalDate.of(2027, 6, 30);
        record.setNextVerifyDate(toDate(manualNext));

        assertTrue(verificationRecordService.addVerificationRecord(record));

        assertEquals(manualNext, toLocalDate(record.getNextVerifyDate()), "手动填写的下次验证日期应保留");
    }

    /**
     * 状态为「取消」时下次验证日期强制清空
     */
    @Test
    void shouldClearNextVerifyDateWhenCancelled() {
        VerificationRecord record = validRecord();
        record.setVerificationStatus("取消");
        record.setVerifyCycle(12);
        record.setNextVerifyDate(toDate(LocalDate.of(2027, 1, 1)));

        assertTrue(verificationRecordService.addVerificationRecord(record));

        assertEquals("取消", record.getVerificationStatus());
        assertNull(record.getNextVerifyDate(), "取消状态下次验证日期应清空");
    }

    /**
     * 验证编号在活动记录内重复时拒绝保存
     */
    @Test
    void shouldRejectDuplicateVerificationNo() {
        VerificationRecord existing = validRecord();
        existing.setId(9L);
        existing.setVerificationNo("EQ-2026-001");
        when(verificationRecordMapper.selectList(any())).thenReturn(List.of(existing));
        when(verificationRecordMapper.selectOne(any())).thenReturn(existing);
        when(verificationRecordMapper.selectOne(any(), anyBoolean())).thenReturn(existing);

        VerificationRecord record = validRecord();
        record.setVerificationNo("EQ-2026-001");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> verificationRecordService.addVerificationRecord(record));
        assertTrue(error.getMessage().contains("验证编号已存在"));
        verify(verificationRecordMapper, never()).insert(any());
    }

    /**
     * 非法验证状态拒绝保存
     */
    @Test
    void shouldRejectInvalidStatus() {
        VerificationRecord record = validRecord();
        record.setVerificationStatus("进行中");

        assertThrows(IllegalArgumentException.class,
                () -> verificationRecordService.addVerificationRecord(record));
        verify(verificationRecordMapper, never()).insert(any());
    }

    /**
     * 更新为计划状态时清空下次验证日期
     */
    @Test
    void shouldClearNextVerifyDateWhenUpdatedToPlan() {
        VerificationRecord existing = validRecord();
        existing.setId(1L);
        existing.setVerificationStatus("完成");
        existing.setVerifyCycle(12);
        existing.setNextVerifyDate(toDate(LocalDate.of(2027, 1, 1)));
        when(verificationRecordMapper.selectById(1L)).thenReturn(existing);
        when(verificationRecordMapper.selectList(any())).thenReturn(List.of(existing));
        when(verificationRecordMapper.selectOne(any(), anyBoolean())).thenReturn(existing);

        VerificationRecord update = validRecord();
        update.setId(1L);
        update.setVerificationStatus("计划");
        update.setVerifyCycle(12);
        update.setNextVerifyDate(toDate(LocalDate.of(2027, 1, 1)));

        assertTrue(verificationRecordService.updateVerificationRecord(update));

        assertNull(update.getNextVerifyDate(), "更新为计划状态后下次验证日期应为空");
        assertEquals("计划", update.getVerificationStatus());
    }

    // endregion

    // region 测试数据构造
    // ===================================
    // 测试数据构造
    // ===================================

    /**
     * 构造必填字段齐全的验证记录
     */
    private VerificationRecord validRecord() {
        VerificationRecord record = new VerificationRecord();
        record.setCategory("equipment");
        record.setVerificationNo("EQ-2026-" + System.nanoTime());
        record.setVerificationName("热风循环烘箱确认");
        record.setRelatedObject("热风循环烘箱");
        record.setExecuteDate(toDate(LocalDate.of(2026, 12, 25)));
        record.setExecutor("陶新文");
        record.setAuditor("张三");
        return record;
    }

    /**
     * LocalDate 转 Date
     */
    private Date toDate(LocalDate date) {
        return Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /**
     * Date 转 LocalDate
     */
    private LocalDate toLocalDate(Date date) {
        if (date == null) {
            return null;
        }
        return Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    // endregion
}
