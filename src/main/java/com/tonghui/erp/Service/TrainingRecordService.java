package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tonghui.erp.Data.Entity.TrainingRecord;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 培训记录服务接口
 * <p>
 * 提供培训记录的CRUD操作、查询、编号生成及到期提醒功能
 * </p>
 */
public interface TrainingRecordService extends IService<TrainingRecord> {

    // region 状态常量
    // ===================================
    // 状态常量
    // ===================================

    /** 培训状态：计划（待开展） */
    String STATUS_PLAN = "计划";

    /** 培训状态：完成（已开展） */
    String STATUS_DONE = "完成";

    /** 培训状态：取消 */
    String STATUS_CANCELLED = "取消";

    // endregion

    // region 基础操作
    // ===================================
    // 基础操作
    // ===================================

    /**
     * 新增培训记录
     *
     * @param trainingRecord 培训记录实体
     * @return 是否成功
     */
    boolean addTrainingRecord(TrainingRecord trainingRecord);

    /**
     * 更新培训记录
     *
     * @param trainingRecord 培训记录实体
     * @return 是否成功
     */
    boolean updateTrainingRecord(TrainingRecord trainingRecord);

    /**
     * 删除培训记录
     *
     * @param id 培训记录ID
     * @return 是否成功
     */
    boolean deleteTrainingRecord(Long id);

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据ID查询培训记录
     *
     * @param id 培训记录ID
     * @return 培训记录实体
     */
    TrainingRecord getTrainingRecordById(Long id);

    /**
     * 根据培训编号查询培训记录
     *
     * @param trainingNo 培训编号
     * @return 培训记录实体
     */
    TrainingRecord getTrainingRecordByNo(String trainingNo);

    /**
     * 获取培训记录列表（分页）
     *
     * @param pageIndex 页码
     * @param pageSize  每页大小
     * @return 分页结果
     */
    Page<TrainingRecord> getTrainingRecordList(int pageIndex, int pageSize);

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询培训记录（支持多条件 + 分页）
     *
     * @param trainingRecord    查询条件（支持培训名称、培训类别、培训形式、培训状态）
     * @param keyword           关键字（对培训编号、培训名称进行模糊匹配，可选）
     * @param trainingDateStart 培训日期开始
     * @param trainingDateEnd   培训日期结束
     * @param pageIndex         页码
     * @param pageSize          每页大小
     * @return 分页结果
     */
    Page<TrainingRecord> queryTrainingRecords(TrainingRecord trainingRecord,
                                               String keyword,
                                               LocalDateTime trainingDateStart, LocalDateTime trainingDateEnd,
                                               int pageIndex, int pageSize);

    // endregion

    // region 编号生成
    // ===================================
    // 编号生成
    // ===================================

    /**
     * 生成培训编号
     * <p>格式：TRAIN-年-序号（如TRAIN-2026-001）</p>
     *
     * @return 培训编号
     */
    String generateTrainingNo();

    // endregion

    // region 到期提醒
    // ===================================
    // 到期提醒
    // ===================================

    /**
     * 查询已到期的培训记录
     * <p>
     * 到期日按 培训日期 + 培训周期(月) 动态计算，排除已取消的记录
     * </p>
     *
     * @param days 提前天数
     * @return 到期培训记录列表
     */
    List<TrainingRecord> getExpiringTrainings(int days);

    // endregion
}
