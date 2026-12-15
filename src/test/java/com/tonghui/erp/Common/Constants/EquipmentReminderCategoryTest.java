package com.tonghui.erp.Common.Constants;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 设备维保提醒模块分类枚举测试
 * <p>
 * 验证设备类型按管理模块归类的规则：生产设备/压力容器归设备管理，
 * 仪器仪表/计量器具归仪器管理，公共设施/设施及检验设备归公共设施管理，
 * 未匹配到任何模块的类型统一兜底归入设备管理。
 * </p>
 */
public class EquipmentReminderCategoryTest {

    /**
     * 设备管理：生产设备、压力容器
     */
    @Test
    public void testDeviceCategory() {
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve("生产设备"), "生产设备应归入设备管理");
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve("压力容器"), "压力容器应归入设备管理");
        assertEquals("设备管理", EquipmentReminderCategory.DEVICE.getModuleName(), "模块名称应为设备管理");
        assertEquals("/equipment_log", EquipmentReminderCategory.DEVICE.getLink(), "跳转路由应为 /equipment_log");
    }

    /**
     * 仪器管理：仪器仪表、计量器具
     */
    @Test
    public void testInstrumentCategory() {
        assertEquals(EquipmentReminderCategory.INSTRUMENT,
                EquipmentReminderCategory.resolve("仪器仪表"), "仪器仪表应归入仪器管理");
        assertEquals(EquipmentReminderCategory.INSTRUMENT,
                EquipmentReminderCategory.resolve("计量器具"), "计量器具应归入仪器管理");
        assertEquals("仪器管理", EquipmentReminderCategory.INSTRUMENT.getModuleName(), "模块名称应为仪器管理");
        assertEquals("/instrument_management", EquipmentReminderCategory.INSTRUMENT.getLink(),
                "跳转路由应为 /instrument_management");
    }

    /**
     * 公共设施管理：公共设施/设施（含存量兼容命名）、检验设备
     */
    @Test
    public void testPublicFacilityCategory() {
        assertEquals(EquipmentReminderCategory.PUBLIC_FACILITY,
                EquipmentReminderCategory.resolve("公共设施/设施"), "公共设施/设施应归入公共设施管理");
        assertEquals(EquipmentReminderCategory.PUBLIC_FACILITY,
                EquipmentReminderCategory.resolve("公共设备/设施"), "公共设备/设施应兼容归入公共设施管理");
        assertEquals(EquipmentReminderCategory.PUBLIC_FACILITY,
                EquipmentReminderCategory.resolve("公共设施"), "公共设施应兼容归入公共设施管理");
        assertEquals(EquipmentReminderCategory.PUBLIC_FACILITY,
                EquipmentReminderCategory.resolve("设施"), "设施应兼容归入公共设施管理");
        assertEquals(EquipmentReminderCategory.PUBLIC_FACILITY,
                EquipmentReminderCategory.resolve("检验设备"), "检验设备应归入公共设施管理");
        assertEquals("公共设施管理", EquipmentReminderCategory.PUBLIC_FACILITY.getModuleName(),
                "模块名称应为公共设施管理");
        assertEquals("/public_facility_management", EquipmentReminderCategory.PUBLIC_FACILITY.getLink(),
                "跳转路由应为 /public_facility_management");
    }

    /**
     * 兜底规则：空值、历史类型、未知类型均归入设备管理
     */
    @Test
    public void testUnknownTypeFallbackToDevice() {
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve(null), "空设备类型应兜底归入设备管理");
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve(""), "空字符串设备类型应兜底归入设备管理");
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve("环境设备"), "历史类型环境设备应兜底归入设备管理");
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve("其他设备"), "历史类型其他设备应兜底归入设备管理");
        assertEquals(EquipmentReminderCategory.DEVICE,
                EquipmentReminderCategory.resolve("未知类型"), "未知类型应兜底归入设备管理");
    }

    /**
     * 设备类型首尾空格应被忽略后再匹配
     */
    @Test
    public void testTrimBeforeResolve() {
        assertEquals(EquipmentReminderCategory.INSTRUMENT,
                EquipmentReminderCategory.resolve(" 计量器具 "), "带首尾空格的设备类型应正确匹配");
    }
}
