package com.tonghui.erp.Common.utils;

import com.tonghui.erp.Data.Entity.AcceptanceOrder;

/**
 * 验收单来源策略
 * <p>
 * 文件完整性只校验采购/物料验收单；成品入库来源的验收单由成品入库流程生成，
 * 不校验验收文件，避免成品入库批次被误判为缺件。
 * </p>
 */
public final class AcceptanceSourcePolicy {

    // region 来源词表
    // ===================================
    // 来源词表
    // ===================================

    /** 来源类型：成品入库 */
    public static final String PRODUCT_INBOUND = "成品入库";

    private AcceptanceSourcePolicy() {
    }

    // endregion

    // region 来源判定
    // ===================================
    // 来源判定
    // ===================================

    /**
     * 判断验收单是否为物料验收单
     * <p>空验收单或成品入库来源返回 false</p>
     *
     * @param acceptance 验收单
     * @return 物料验收单返回 true
     */
    public static boolean isMaterialAcceptance(AcceptanceOrder acceptance) {
        return acceptance != null && isMaterialSource(acceptance.getSourceType());
    }

    /**
     * 判断验收单来源类型是否属于物料验收
     * <p>来源为空时按物料验收处理，兼容历史数据</p>
     *
     * @param sourceType 验收单来源类型
     * @return 非成品入库返回 true
     */
    public static boolean isMaterialSource(String sourceType) {
        return !PRODUCT_INBOUND.equals(sourceType);
    }

    // endregion
}
