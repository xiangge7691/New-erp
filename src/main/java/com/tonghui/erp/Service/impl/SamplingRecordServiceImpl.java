package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Data.Entity.SamplingRecord;
import com.tonghui.erp.Data.Entity.WorkOrder;
import com.tonghui.erp.Data.mapper.SamplingRecordMapper;
import com.tonghui.erp.Data.mapper.WorkOrderMapper;
import com.tonghui.erp.Service.SamplingRecordService;
import com.tonghui.erp.Common.utils.CodeUniqueChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 取样记录服务实现类
 * <p>
 * 实现SamplingRecordService接口，提供取样记录的编号生成、唯一性校验与工单归属解析业务逻辑，
 * 编号生成通过对Mapper原生SQL查询绕过软删除过滤，保证编号不与已删除记录冲突
 * </p>
 */
@Service
public class SamplingRecordServiceImpl extends ServiceImpl<SamplingRecordMapper, SamplingRecord> implements SamplingRecordService {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /**
     * 序列号生成服务
     */
    @Autowired
    private SequenceServiceImpl sequenceService;

    /**
     * 生产任务数据访问层（手工取样补全工单归属）
     */
    @Autowired
    private WorkOrderMapper workOrderMapper;

    // endregion

    // region 编号生成与校验
    // ===================================
    // 编号生成与校验
    // ===================================

    /**
     * 生成取样编号
     *
     * @return 生成的唯一取样编号
     */
    @Override
    public String generateCode() {
        return sequenceService.generateSamplingCode();
    }

    /**
     * 校验取样编号是否唯一
     * <p>
     * 通过Mapper原生SQL统计包含软删除记录在内的全部记录，
     * 避免已软删除记录占用的编号被误判为可用导致唯一索引冲突
     * </p>
     *
     * @param code      取样编号
     * @param excludeId 需要排除的记录ID（修改时传入，新增时传null）
     * @return 唯一返回true，否则返回false
     */
    @Override
    public boolean isCodeUnique(String code, Long excludeId) {
        return CodeUniqueChecker.isCodeUnique(code, excludeId, baseMapper::countByCodeIncludeDeleted);
    }

    // endregion

    // region 工单归属解析
    // ===================================
    // 工单归属解析
    // ===================================

    /**
     * 按被检对象名称与批号解析唯一的关联生产任务ID
     * <p>
     * 批号在不同品种间可重复，必须同时限定品种名称；仅有唯一工单时才返回，
     * 无法唯一确定时返回 null，避免把取样记录错误归属到别的批次。
     * </p>
     *
     * @param objectName   被检对象名称（制剂名称）
     * @param batchNo      批号
     * @param itemCategory 被检品属性（生产原料不关联生产任务）
     * @return 唯一的生产任务ID，无法唯一确定时返回 null
     */
    @Override
    public Long resolveWorkOrderId(String objectName, String batchNo, String itemCategory) {
        if (!StringUtils.hasText(objectName) || !StringUtils.hasText(batchNo)) {
            return null;
        }
        // 生产原料不关联生产任务
        if (!"中间产品".equals(itemCategory) && !"成品".equals(itemCategory)) {
            return null;
        }
        List<WorkOrder> orders = workOrderMapper.selectList(new QueryWrapper<WorkOrder>()
                .select("work_order_id")
                .eq("batch_number", batchNo)
                .eq("preparation_name", objectName));
        return orders.size() == 1 ? orders.get(0).getWorkOrderId() : null;
    }

    // endregion
}