package com.tonghui.erp.Common.utils;

import com.tonghui.erp.Data.Entity.AcceptanceOrder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验收单来源策略测试
 * <p>
 * 验证文件完整性只校验采购/物料验收单：成品入库来源与空验收单不校验，
 * 来源为空的历史数据按物料验收处理。
 * </p>
 */
public class AcceptanceSourcePolicyTest {

    /**
     * 采购/领料等物料来源应判定为物料验收
     */
    @Test
    public void testMaterialSource() {
        assertTrue(AcceptanceSourcePolicy.isMaterialSource("采购入库"), "采购入库应为物料验收");
        assertTrue(AcceptanceSourcePolicy.isMaterialSource("退货重发"), "退货重发应为物料验收");
        assertTrue(AcceptanceSourcePolicy.isMaterialSource("领料入库"), "领料入库应为物料验收");
        assertTrue(AcceptanceSourcePolicy.isMaterialSource(null), "空来源应按物料验收兼容");
    }

    /**
     * 成品入库来源不应判定为物料验收
     */
    @Test
    public void testProductInboundSource() {
        assertFalse(AcceptanceSourcePolicy.isMaterialSource(AcceptanceSourcePolicy.PRODUCT_INBOUND),
                "成品入库来源不应为物料验收");
    }

    /**
     * 验收单实体判定：空对象返回 false，成品入库返回 false，物料来源返回 true
     */
    @Test
    public void testMaterialAcceptance() {
        assertFalse(AcceptanceSourcePolicy.isMaterialAcceptance(null), "空验收单不应为物料验收");

        AcceptanceOrder productInbound = new AcceptanceOrder();
        productInbound.setSourceType(AcceptanceSourcePolicy.PRODUCT_INBOUND);
        assertFalse(AcceptanceSourcePolicy.isMaterialAcceptance(productInbound),
                "成品入库验收单不应为物料验收");

        AcceptanceOrder purchase = new AcceptanceOrder();
        purchase.setSourceType("采购入库");
        assertTrue(AcceptanceSourcePolicy.isMaterialAcceptance(purchase), "采购验收单应为物料验收");
    }
}
