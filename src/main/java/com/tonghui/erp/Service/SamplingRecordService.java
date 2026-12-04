package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.tonghui.erp.Data.Entity.SamplingRecord;

/**
 * 取样记录服务接口
 * <p>
 * 提供取样记录的基础CRUD、取样编号生成及编号唯一性校验等业务能力，
 * 用于质量检验模块的取样过程记录管理
 * </p>
 */
public interface SamplingRecordService extends IService<SamplingRecord> {

    /**
     * 生成取样编号
     * <p>
     * 编号格式：QY-YYYYMMDD-NNN，自动生成当天最大序号的下一个编号
     * </p>
     *
     * @return 生成的唯一取样编号
     */
    String generateCode();

    /**
     * 校验取样编号是否唯一
     * <p>
     * 用于新增或修改时校验编号，排除指定ID自身的记录，避免修改时误判重复
     * </p>
     *
     * @param code     取样编号
     * @param excludeId 需要排除的记录ID（修改时传入，新增时传null）
     * @return 唯一返回true，否则返回false
     */
    boolean isCodeUnique(String code, Long excludeId);

    /**
     * 按被检对象名称与批号解析唯一的关联生产任务ID
     * <p>
     * 用于手工新增取样记录时补全工单归属：仅当同品种、同批号的有效生产任务唯一时返回；
     * 同品种同批号存在多张工单（数据异常）时返回 null，交由查询侧按批号+品种兜底匹配。
     * 批号在不同品种间可重复，因此必须同时限定被检对象名称。
     * </p>
     *
     * @param objectName   被检对象名称（制剂名称）
     * @param batchNo      批号
     * @param itemCategory 被检品属性（生产原料不关联生产任务）
     * @return 唯一的生产任务ID，无法唯一确定时返回 null
     */
    Long resolveWorkOrderId(String objectName, String batchNo, String itemCategory);
}