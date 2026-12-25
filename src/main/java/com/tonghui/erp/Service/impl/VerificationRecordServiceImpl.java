package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.utils.SoftDeleteCleanHelper;
import com.tonghui.erp.Data.Entity.VerificationRecord;
import com.tonghui.erp.Data.mapper.VerificationRecordMapper;
import com.tonghui.erp.Service.VerificationRecordService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * 验证记录服务实现类
 * <p>
 * 实现VerificationRecordService接口，提供验证记录相关的业务逻辑处理，
 * 包括增删改查、高级查询、状态与下次验证日期推算、到期提醒等功能
 * </p>
 */
@Service
public class VerificationRecordServiceImpl extends ServiceImpl<VerificationRecordMapper, VerificationRecord>
        implements VerificationRecordService {

    // region 常量定义
    // ===================================
    // 常量定义
    // ===================================

    /** 验证状态：计划 */
    private static final String STATUS_PLAN = "计划";

    /** 验证状态：完成 */
    private static final String STATUS_DONE = "完成";

    /** 验证状态：取消 */
    private static final String STATUS_CANCELLED = "取消";

    /** 允许的验证状态取值 */
    private static final Set<String> ALLOWED_STATUSES = Set.of(STATUS_PLAN, STATUS_DONE, STATUS_CANCELLED);

    /** 允许的验证类别取值 */
    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "equipment", "building", "process", "cleaning", "facility", "method");

    // endregion

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /** 软删除统一清理工具 */
    @Autowired
    private SoftDeleteCleanHelper softDeleteCleanHelper;

    // endregion

    // region 数据清理接口
    // ===================================
    // 数据清理接口
    // ===================================

    /**
     * 清理指定验证编号下已被软删除的记录（释放唯一键约束）
     *
     * @param verificationNo 验证编号
     * @return 清理的记录数
     */
    public int cleanSoftDeletedByVerificationNo(String verificationNo) {
        return softDeleteCleanHelper.cleanByUniqueField(baseMapper, "verification_no", verificationNo);
    }

    // endregion

    // region 基础CRUD操作
    // ===================================
    // 基础CRUD操作
    // ===================================

    /**
     * 新增验证记录
     * <p>
     * 验证编号手动填写，活动记录内唯一；状态默认「计划」；
     * 状态为「完成」且未手动填写下次验证日期时按 执行日期 + 验证周期(月) 自动推算，
     * 状态为「计划/取消」时下次验证日期清空。
     * </p>
     *
     * @param verificationRecord 验证记录实体
     * @return 是否成功
     */
    @Override
    @Transactional
    public boolean addVerificationRecord(VerificationRecord verificationRecord) {
        if (verificationRecord == null) {
            throw new IllegalArgumentException("验证记录不能为空");
        }
        normalizeCategory(verificationRecord);
        verificationRecord.setVerificationStatus(
                normalizeStatus(verificationRecord.getVerificationStatus(), STATUS_PLAN));
        validateRecord(verificationRecord);

        // 活动记录判重（软删除记录允许复用，保存前再物理清理）
        VerificationRecord existing = getByVerificationNo(verificationRecord.getVerificationNo());
        if (existing != null) {
            throw new IllegalArgumentException("验证编号已存在：" + verificationRecord.getVerificationNo());
        }
        cleanSoftDeletedByVerificationNo(verificationRecord.getVerificationNo());

        verificationRecord.setNextVerifyDate(resolveNextVerifyDate(verificationRecord));
        boolean saved = this.save(verificationRecord);
        fillOverdue(verificationRecord);
        return saved;
    }

    /**
     * 更新验证记录
     * <p>
     * 下次验证日期按状态重新解析：完成时保留前端传入的手动值，为空则按执行日期 + 周期推算；
     * 计划/取消时强制清空。updateById 会忽略 null，因此可空字段通过 LambdaUpdateWrapper 显式写入。
     * </p>
     *
     * @param verificationRecord 验证记录实体
     * @return 是否成功
     */
    @Override
    @Transactional
    public boolean updateVerificationRecord(VerificationRecord verificationRecord) {
        if (verificationRecord == null || verificationRecord.getId() == null) {
            throw new IllegalArgumentException("验证记录ID不能为空");
        }
        VerificationRecord existing = this.getById(verificationRecord.getId());
        if (existing == null) {
            throw new IllegalArgumentException("验证记录不存在");
        }
        if (verificationRecord.getCategory() == null) {
            verificationRecord.setCategory(existing.getCategory());
        }
        normalizeCategory(verificationRecord);
        String fallbackStatus = StringUtils.hasText(existing.getVerificationStatus())
                ? existing.getVerificationStatus() : STATUS_PLAN;
        verificationRecord.setVerificationStatus(
                normalizeStatus(verificationRecord.getVerificationStatus(), fallbackStatus));
        validateRecord(verificationRecord);

        // 验证编号唯一性校验（排除自身，含软删除记录清理，释放唯一索引 uk_verification_no）
        if (StringUtils.hasText(verificationRecord.getVerificationNo())) {
            VerificationRecord duplicate = getByVerificationNo(verificationRecord.getVerificationNo());
            if (duplicate != null && !duplicate.getId().equals(verificationRecord.getId())) {
                throw new IllegalArgumentException("验证编号已存在：" + verificationRecord.getVerificationNo());
            }
            cleanSoftDeletedByVerificationNo(verificationRecord.getVerificationNo());
        }

        Date nextVerifyDate = resolveNextVerifyDate(verificationRecord);
        verificationRecord.setNextVerifyDate(nextVerifyDate);
        boolean updated = this.updateById(verificationRecord);
        // 显式更新可能为空的字段，避免 MyBatis-Plus updateById 忽略 null
        this.lambdaUpdate()
                .eq(VerificationRecord::getId, verificationRecord.getId())
                .set(VerificationRecord::getVerificationStatus, verificationRecord.getVerificationStatus())
                .set(VerificationRecord::getVerifyCycle, verificationRecord.getVerifyCycle())
                .set(VerificationRecord::getNextVerifyDate, nextVerifyDate)
                .set(VerificationRecord::getRemark, verificationRecord.getRemark())
                .update();
        fillOverdue(verificationRecord);
        return updated;
    }

    /**
     * 删除验证记录（软删除）
     *
     * @param id 验证记录ID
     * @return 是否成功
     */
    @Override
    @Transactional
    public boolean deleteVerificationRecord(Long id) {
        return this.removeById(id);
    }

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据ID查询验证记录
     *
     * @param id 验证记录ID
     * @return 验证记录实体
     */
    @Override
    public VerificationRecord getVerificationRecordById(Long id) {
        VerificationRecord record = this.getById(id);
        fillOverdue(record);
        return record;
    }

    /**
     * 获取验证记录列表（分页）
     *
     * @param pageIndex 页码
     * @param pageSize  每页大小
     * @return 分页结果
     */
    @Override
    public Page<VerificationRecord> getVerificationRecordList(int pageIndex, int pageSize) {
        Page<VerificationRecord> page = new Page<>(pageIndex, pageSize);
        QueryWrapper<VerificationRecord> wrapper = new QueryWrapper<>();
        wrapper.eq("is_deleted", 0);
        wrapper.orderByDesc("execute_date");
        Page<VerificationRecord> result = this.page(page, wrapper);
        fillOverdue(result.getRecords());
        return result;
    }

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询验证记录（支持多条件 + 分页）
     *
     * @param verificationRecord 查询条件
     * @param keyword            关键字（对验证编号、验证名称、关联对象进行模糊匹配，可选）
     * @param executeDateStart   执行日期开始
     * @param executeDateEnd     执行日期结束
     * @param nextVerifyDateStart 下次验证日期开始
     * @param nextVerifyDateEnd   下次验证日期结束
     * @param createdTimeStart   创建时间开始
     * @param createdTimeEnd     创建时间结束
     * @param updatedTimeStart   更新时间开始
     * @param updatedTimeEnd     更新时间结束
     * @param pageIndex          页码
     * @param pageSize           每页大小
     * @return 分页结果
     */
    @Override
    public Page<VerificationRecord> queryVerificationRecords(VerificationRecord verificationRecord,
                                                              String keyword,
                                                              LocalDateTime executeDateStart, LocalDateTime executeDateEnd,
                                                              LocalDateTime nextVerifyDateStart, LocalDateTime nextVerifyDateEnd,
                                                              LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                                              LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                                              int pageIndex, int pageSize) {
        Page<VerificationRecord> page = new Page<>(pageIndex, pageSize);
        QueryWrapper<VerificationRecord> wrapper = new QueryWrapper<>();

        wrapper.eq("is_deleted", 0);

        if (StringUtils.hasText(keyword)) {
            // 关键字对验证编号、验证名称、关联对象进行模糊匹配
            wrapper.and(w -> w.like("verification_no", keyword).or().like("verification_name", keyword)
                    .or().like("related_object", keyword));
        }

        if (StringUtils.hasText(verificationRecord.getCategory())) {
            wrapper.eq("category", verificationRecord.getCategory());
        }

        // 验证状态精确匹配（计划/完成/取消）
        if (StringUtils.hasText(verificationRecord.getVerificationStatus())) {
            wrapper.eq("verification_status", verificationRecord.getVerificationStatus());
        }

        if (StringUtils.hasText(verificationRecord.getVerificationNo())) {
            wrapper.like("verification_no", verificationRecord.getVerificationNo());
        }

        if (StringUtils.hasText(verificationRecord.getVerificationName())) {
            wrapper.like("verification_name", verificationRecord.getVerificationName());
        }

        if (StringUtils.hasText(verificationRecord.getRelatedObject())) {
            wrapper.like("related_object", verificationRecord.getRelatedObject());
        }

        if (StringUtils.hasText(verificationRecord.getExecutor())) {
            wrapper.like("executor", verificationRecord.getExecutor());
        }

        if (StringUtils.hasText(verificationRecord.getAuditor())) {
            wrapper.like("auditor", verificationRecord.getAuditor());
        }

        // 执行日期范围查询
        if (executeDateStart != null) {
            wrapper.ge("execute_date", executeDateStart);
        }
        if (executeDateEnd != null) {
            wrapper.le("execute_date", executeDateEnd);
        }

        // 下次验证日期范围查询
        if (nextVerifyDateStart != null) {
            wrapper.ge("next_verify_date", nextVerifyDateStart);
        }
        if (nextVerifyDateEnd != null) {
            wrapper.le("next_verify_date", nextVerifyDateEnd);
        }

        // 创建时间范围查询
        if (createdTimeStart != null) {
            wrapper.ge("created_time", createdTimeStart);
        }
        if (createdTimeEnd != null) {
            wrapper.le("created_time", createdTimeEnd);
        }

        // 更新时间范围查询
        if (updatedTimeStart != null) {
            wrapper.ge("updated_time", updatedTimeStart);
        }
        if (updatedTimeEnd != null) {
            wrapper.le("updated_time", updatedTimeEnd);
        }

        wrapper.orderByDesc("execute_date");

        Page<VerificationRecord> result = this.page(page, wrapper);
        fillOverdue(result.getRecords());
        return result;
    }

    // endregion

    // region 业务规则辅助
    // ===================================
    // 业务规则辅助
    // ===================================

    /**
     * 规范化验证类别：去除首尾空白
     */
    private void normalizeCategory(VerificationRecord record) {
        if (record.getCategory() != null) {
            record.setCategory(record.getCategory().trim());
        }
    }

    /**
     * 校验并规范化验证状态
     *
     * @param status   传入状态
     * @param fallback 未传时的默认状态
     * @return 规范化后的状态
     */
    private String normalizeStatus(String status, String fallback) {
        if (!StringUtils.hasText(status)) {
            return fallback;
        }
        String trimmed = status.trim();
        if (!ALLOWED_STATUSES.contains(trimmed)) {
            throw new IllegalArgumentException("验证状态不合法：" + trimmed + "，仅支持 计划/完成/取消");
        }
        return trimmed;
    }

    /**
     * 校验验证记录必填项与取值范围
     */
    private void validateRecord(VerificationRecord record) {
        if (!StringUtils.hasText(record.getCategory())
                || !ALLOWED_CATEGORIES.contains(record.getCategory())) {
            throw new IllegalArgumentException("验证类别不合法，仅支持 equipment/building/process/cleaning/facility/method");
        }
        if (!StringUtils.hasText(record.getVerificationNo())) {
            throw new IllegalArgumentException("验证编号不能为空");
        }
        if (!StringUtils.hasText(record.getVerificationName())) {
            throw new IllegalArgumentException("验证名称不能为空");
        }
        if (!StringUtils.hasText(record.getRelatedObject())) {
            throw new IllegalArgumentException("关联对象不能为空");
        }
        if (record.getExecuteDate() == null) {
            throw new IllegalArgumentException("执行日期不能为空");
        }
        if (!StringUtils.hasText(record.getExecutor())) {
            throw new IllegalArgumentException("执行人不能为空");
        }
        if (!StringUtils.hasText(record.getAuditor())) {
            throw new IllegalArgumentException("审核人不能为空");
        }
        if (record.getVerifyCycle() != null && record.getVerifyCycle() < 0) {
            throw new IllegalArgumentException("验证周期不能小于 0");
        }
    }

    /**
     * 解析下次验证日期
     * <p>状态为完成：优先保留手动填写的下次验证日期，未填写且验证周期已配置时按执行日期 + 周期(月)推算；
     * 状态为计划/取消：下次验证日期清空。</p>
     *
     * @param record 验证记录
     * @return 下次验证日期
     */
    private Date resolveNextVerifyDate(VerificationRecord record) {
        if (!STATUS_DONE.equals(record.getVerificationStatus())) {
            return null;
        }
        if (record.getNextVerifyDate() != null) {
            return record.getNextVerifyDate();
        }
        if (record.getExecuteDate() == null || record.getVerifyCycle() == null) {
            return null;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(record.getExecuteDate());
        calendar.add(Calendar.MONTH, record.getVerifyCycle());
        return calendar.getTime();
    }

    /**
     * 按验证编号查询活动记录
     */
    private VerificationRecord getByVerificationNo(String verificationNo) {
        QueryWrapper<VerificationRecord> wrapper = new QueryWrapper<>();
        wrapper.eq("verification_no", verificationNo);
        wrapper.eq("is_deleted", 0);
        return this.getOne(wrapper, false);
    }

    /**
     * 填充逾期标识：状态为计划且执行日期早于今天
     */
    private void fillOverdue(VerificationRecord record) {
        if (record == null) {
            return;
        }
        LocalDate executeDate = toLocalDate(record.getExecuteDate());
        record.setOverdue(STATUS_PLAN.equals(record.getVerificationStatus())
                && executeDate != null && executeDate.isBefore(LocalDate.now()));
    }

    /**
     * 批量填充逾期标识
     */
    private void fillOverdue(List<VerificationRecord> records) {
        if (records == null) {
            return;
        }
        records.forEach(this::fillOverdue);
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

    // region 到期提醒
    // ===================================
    // 到期提醒
    // ===================================

    /**
     * 查询已到期及即将到期的验证计划（仅状态为「计划」，按执行日期判断）
     *
     * @param days 提前天数
     * @return 到期验证计划列表
     */
    @Override
    public List<VerificationRecord> getExpiringVerifications(int days) {
        Date today = new Date();
        Calendar cal = Calendar.getInstance();
        cal.setTime(today);
        cal.add(Calendar.DAY_OF_MONTH, days);
        Date warningDate = cal.getTime();

        List<VerificationRecord> records = baseMapper.selectExpiringVerifications(warningDate);
        fillOverdue(records);
        return records;
    }

    // endregion
}
