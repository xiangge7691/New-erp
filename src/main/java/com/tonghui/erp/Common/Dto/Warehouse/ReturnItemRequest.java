package com.tonghui.erp.Common.Dto.Warehouse;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 退库请求项DTO
 * <p>
 * 指定要退库的出库明细批次及本次退库数量：优先按 stockId 定位（兼容无入库单的盘点盘盈库存行），
 * 未传 stockId 时按库存标识（物料编码_入库单号）定位
 * </p>
 */
@Data
public class ReturnItemRequest {

    /**
     * 库存批次ID（可选，优先于库存标识）
     */
    private Long stockId;

    /**
     * 库存标识（格式：物料编码_入库单号）
     */
    private String inventoryKey;

    /**
     * 本次退库数量（必须大于0且不超过可退数量）
     */
    private BigDecimal returnQuantity;
}
