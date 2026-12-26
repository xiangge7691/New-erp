package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.tonghui.erp.Common.Dto.System.DashboardExpiryConfigDto;
import com.tonghui.erp.Common.Dto.System.SystemConfigDto;
import com.tonghui.erp.Data.Entity.SystemConfig;

import java.util.List;

/**
 * 系统配置业务接口
 */
public interface SystemConfigService extends IService<SystemConfig> {

    // region 配置键常量
    // ===================================
    // 配置键常量
    // ===================================

    /** 自动新建配置时的默认业务模块 */
    String GROUP_DEFAULT = "系统管理";

    /** 库存效期提醒天数 */
    String KEY_STOCK_DAYS = "dashboard.expiry.stock.days";
    /** 设备维保提醒天数（旧版兼容，已拆分为设备管理/仪器管理/公共设施管理三个配置） */
    String KEY_EQUIPMENT_DAYS = "dashboard.expiry.equipment.days";
    /** 设备管理维保提醒天数（生产设备、压力容器） */
    String KEY_EQUIPMENT_DEVICE_DAYS = "dashboard.expiry.equipment.device.days";
    /** 仪器管理维保提醒天数（仪器仪表、计量器具） */
    String KEY_EQUIPMENT_INSTRUMENT_DAYS = "dashboard.expiry.equipment.instrument.days";
    /** 公共设施管理维保提醒天数（公共设施/设施、检验设备） */
    String KEY_EQUIPMENT_FACILITY_DAYS = "dashboard.expiry.equipment.facility.days";
    /** 人员健康证提醒天数 */
    String KEY_HEALTH_CERT_DAYS = "dashboard.expiry.healthCert.days";
    /** 人员证书提醒天数 */
    String KEY_PERSONNEL_CERT_DAYS = "dashboard.expiry.personnelCert.days";
    /** 环境消毒提醒天数 */
    String KEY_DISINFECTION_DAYS = "dashboard.expiry.disinfection.days";
    /** 机构证照提醒天数 */
    String KEY_ORGANIZATION_DAYS = "dashboard.expiry.organization.days";
    /** 清洁提醒天数 */
    String KEY_CLEANING_DAYS = "dashboard.expiry.cleaning.days";
    /** 供应商审核提醒天数 */
    String KEY_SUPPLIER_AUDIT_DAYS = "dashboard.expiry.supplierAudit.days";
    /** 培训提醒天数 */
    String KEY_TRAINING_DAYS = "dashboard.expiry.training.days";
    /** 验证提醒天数 */
    String KEY_VERIFICATION_DAYS = "dashboard.expiry.verification.days";
    /** 留样到期提醒天数 */
    String KEY_RETAINED_SAMPLE_DAYS = "dashboard.expiry.retainedSample.days";
    /** 制剂批件过期提醒天数 */
    String KEY_APPROVAL_DAYS = "dashboard.expiry.approval.days";

    /** 成品月均出库统计月数（前 N 个完整自然月） */
    String KEY_FINISHED_STOCK_AVG_MONTHS = "dashboard.finishedStock.avgMonths";
    /** 成品库存预警月数（可支撑时间低于该值时提醒生产） */
    String KEY_FINISHED_STOCK_WARNING_MONTHS = "dashboard.finishedStock.warningMonths";
    /** 成品近效期天数（有效期在该天数内的批次视为近效期） */
    String KEY_FINISHED_STOCK_NEAR_EXPIRY_DAYS = "dashboard.finishedStock.nearExpiryDays";

    /** 是否必须 PDA 扫码入库（true 时禁止网页端直接入库，必须走 PDA 扫码确认） */
    String KEY_PDA_SCAN_REQUIRED_INBOUND = "stock.pda.required.inbound";
    /** 是否必须 PDA 扫码出库（true 时禁止网页端直接出库/确认出库，必须走 PDA 扫码确认） */
    String KEY_PDA_SCAN_REQUIRED_OUTBOUND = "stock.pda.required.outbound";

    /** 默认提醒天数 */
    int DEFAULT_EXPIRY_DAYS = 30;
    /** 成品月均出库统计默认月数 */
    int DEFAULT_FINISHED_STOCK_AVG_MONTHS = 3;
    /** 成品库存预警默认月数 */
    int DEFAULT_FINISHED_STOCK_WARNING_MONTHS = 3;
    /** 成品近效期默认天数 */
    int DEFAULT_FINISHED_STOCK_NEAR_EXPIRY_DAYS = 90;

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据配置键查询配置
     *
     * @param key 配置键
     * @return 配置实体，不存在返回null
     */
    SystemConfig getByKey(String key);

    /**
     * 获取字符串配置值（带默认值）
     *
     * @param key          配置键
     * @param defaultValue 默认值
     * @return 配置值
     */
    String getString(String key, String defaultValue);

    /**
     * 获取整型配置值（带默认值）
     *
     * @param key          配置键
     * @param defaultValue 默认值
     * @return 配置值
     */
    int getInt(String key, int defaultValue);

    /**
     * 按业务模块查询配置项（模糊匹配，传全称时等价于精确查询）
     *
     * @param group 业务模块（如 库存 或 库存管理）
     * @return 配置项列表
     */
    List<SystemConfig> getByGroup(String group);

    /**
     * 查询全部业务模块（配置页分组/筛选下拉用）
     *
     * @return 业务模块列表（去重，按模块名升序）
     */
    List<String> listGroups();

    /**
     * 查询全部配置项
     *
     * @return 配置项列表
     */
    List<SystemConfig> listAll();

    /**
     * 按业务模块与关键字搜索配置项
     *
     * @param group   业务模块（可选，模糊匹配，如 库存 或 库存管理）
     * @param keyword 关键字（可选，模糊匹配配置名称或配置键）
     * @return 配置项列表（按模块、配置ID升序）
     */
    List<SystemConfig> search(String group, String keyword);

    /**
     * 校验配置键是否唯一（绕过软删除）
     *
     * @param key       配置键
     * @param excludeId 排除的配置ID（修改时传入）
     * @return true唯一/false重复
     */
    boolean isKeyUnique(String key, Long excludeId);

    // endregion

    // region 更新操作
    // ===================================
    // 更新操作
    // ===================================

    /**
     * 根据配置键更新配置值
     *
     * @param key   配置键
     * @param value 配置值
     */
    void updateValue(String key, String value);

    /**
     * 批量保存配置值
     *
     * @param items 配置项列表（仅使用 configKey 与 configValue）
     */
    void batchSave(List<SystemConfigDto> items);

    // endregion

    // region 聚合查询
    // ===================================
    // 聚合查询
    // ===================================

    /**
     * 获取首页到期提醒天数配置
     *
     * @return 各分类提醒天数
     */
    DashboardExpiryConfigDto getDashboardExpiryConfig();

    /**
     * 是否开启"必须 PDA 扫码入库"
     * <p>读取配置键 stock.pda.required.inbound，缺省按关闭处理</p>
     *
     * @return true 表示必须通过 PDA 扫码入库
     */
    boolean isPdaScanRequiredInbound();

    /**
     * 是否开启"必须 PDA 扫码出库"
     * <p>读取配置键 stock.pda.required.outbound，缺省按关闭处理</p>
     *
     * @return true 表示必须通过 PDA 扫码出库
     */
    boolean isPdaScanRequiredOutbound();

    // endregion
}
