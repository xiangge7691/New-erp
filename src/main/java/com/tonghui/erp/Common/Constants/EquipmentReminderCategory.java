package com.tonghui.erp.Common.Constants;

import java.util.Set;

/**
 * 设备维保提醒模块分类枚举
 * <p>
 * 首页设备维保提醒按设备所属管理模块拆分为设备管理、仪器管理、公共设施管理三类：
 * 设备管理对应生产设备/压力容器，仪器管理对应仪器仪表/计量器具，
 * 公共设施管理对应公共设施/设施、检验设备。
 * 未匹配到任何模块的设备类型（含空值、历史类型）统一兜底归入设备管理，保证提醒不丢失。
 * </p>
 */
public enum EquipmentReminderCategory {

    // region 枚举值
    // ===================================
    // 枚举值
    // ===================================

    /**
     * 设备管理（生产设备、压力容器）
     */
    DEVICE("设备管理",
            Set.of("生产设备", "压力容器"),
            "/equipment_log"),

    /**
     * 仪器管理（仪器仪表、计量器具）
     */
    INSTRUMENT("仪器管理",
            Set.of("仪器仪表", "计量器具"),
            "/instrument_management"),

    /**
     * 公共设施管理（公共设施/设施、检验设备）
     * <p>
     * 兼容“公共设施/设施”“公共设备/设施”“公共设施”“设施”等存量命名。
     * </p>
     */
    PUBLIC_FACILITY("公共设施管理",
            Set.of("公共设施/设施", "公共设备/设施", "公共设施", "设施", "检验设备"),
            "/public_facility_management");

    // endregion

    // region 字段与构造方法
    // ===================================
    // 字段与构造方法
    // ===================================

    /**
     * 模块名称（同时作为待办事项的提醒类型 todoType 与来源模块）
     */
    private final String moduleName;

    /**
     * 归属于该模块的设备类型集合
     */
    private final Set<String> equipmentTypes;

    /**
     * 提醒对应的前端页面路由
     */
    private final String link;

    /**
     * 构造方法
     *
     * @param moduleName     模块名称
     * @param equipmentTypes 设备类型集合
     * @param link           前端页面路由
     */
    EquipmentReminderCategory(String moduleName, Set<String> equipmentTypes, String link) {
        this.moduleName = moduleName;
        this.equipmentTypes = equipmentTypes;
        this.link = link;
    }

    // endregion

    // region 分类解析
    // ===================================
    // 分类解析
    // ===================================

    /**
     * 按设备类型解析所属提醒模块
     * <p>未匹配到已定义模块（含空值、历史类型、其他类型）时兜底归入设备管理。</p>
     *
     * @param equipmentType 设备类型（equipment.equipment_type）
     * @return 所属提醒模块，不会返回null
     */
    public static EquipmentReminderCategory resolve(String equipmentType) {
        if (equipmentType == null) {
            return DEVICE;
        }
        String trimmed = equipmentType.trim();
        for (EquipmentReminderCategory category : values()) {
            if (category.equipmentTypes.contains(trimmed)) {
                return category;
            }
        }
        // 未匹配到任何模块时兜底归入设备管理，避免提醒丢失
        return DEVICE;
    }

    // endregion

    // region 属性访问
    // ===================================
    // 属性访问
    // ===================================

    /**
     * 获取模块名称
     *
     * @return 模块名称
     */
    public String getModuleName() {
        return moduleName;
    }

    /**
     * 获取归属于该模块的设备类型集合
     *
     * @return 设备类型集合
     */
    public Set<String> getEquipmentTypes() {
        return equipmentTypes;
    }

    /**
     * 获取前端页面路由
     *
     * @return 路由路径
     */
    public String getLink() {
        return link;
    }

    // endregion
}
