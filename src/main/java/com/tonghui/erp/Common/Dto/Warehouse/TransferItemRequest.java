package com.tonghui.erp.Common.Dto.Warehouse;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 调拨请求项DTO
 * <p>
 * 指定要调拨的库存批次及调拨数量：优先按 stockId 定位（兼容无入库单的盘点盘盈库存行），
 * 未传 stockId 时按库存标识（物料编码_入库单号）定位
 * </p>
 */
@Data
public class TransferItemRequest {

    /**
     * 调出库存批次ID（可选，优先于库存标识）
     */
    private Long stockId;

    /**
     * 调出库存标识（格式：物料编码_入库单号）
     */
    private String inventoryKey;

    /**
     * 调拨数量（必须大于0且不超过调出库存）
     */
    private BigDecimal transferQuantity;
}
