package com.tonghui.erp.Common.Dto.Warehouse;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 盘点请求项DTO
 * <p>
 * 支持三种定位方式：
 * 1. stockId：库存批次ID（优先，兼容无入库单的盘点盘盈库存行）
 * 2. inventoryKey：库存标识（格式：物料编码_入库单号）
 * 3. itemCode + batchNo：手工添加的物料明细项（未入过库、无库存行，按盘盈处理）
 * </p>
 */
@Data
public class CheckItemRequest {

    /**
     * 库存标识（格式：物料编码_入库单号）
     */
    private String inventoryKey;

    /**
     * 库存批次ID（可选，优先于 inventoryKey）
     */
    private Long stockId;

    /**
     * 物料编码（手工添加物料明细时必填）
     */
    private String itemCode;

    /**
     * 批号（手工添加物料明细时必填）
     */
    private String batchNo;

    /**
     * 物料状态（手工添加物料明细时可选，默认合格；取值：合格/待检/不合格）
     */
    private String stockStatus;

    /**
     * 实盘数量（不能为负数；手工添加物料明细时必须大于0）
     */
    private BigDecimal actualStock;
}
