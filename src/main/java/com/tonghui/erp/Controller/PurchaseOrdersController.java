package com.tonghui.erp.Controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tonghui.erp.Common.Constants.OperationType;
import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.annotation.OperationLog;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Purchase.PurchaseOrdersWithItemsDto;
import com.tonghui.erp.Data.Entity.PurchaseOrders;
import com.tonghui.erp.Service.AcceptanceOrderService;
import com.tonghui.erp.Service.PurchaseOrdersService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 采购订单控制器
 *
 * 接口清单：
 * ┌────┬──────────────────────────────────────────┬────────┬─────────────────────────────────┐
 * │ #  │ 接口                                     │ 方法   │ 说明                            │
 * ├────┼──────────────────────────────────────────┼────────┼─────────────────────────────────┤
 * │ 1  │ /api/purchase-orders                     │ GET    │ 分页查询采购订单列表            │
 * │ 2  │ /api/purchase-orders/{id}                │ GET    │ 获取采购订单详情                │
 * │ 3  │ /api/purchase-orders                     │ POST   │ 新增采购订单                    │
 * │ 4  │ /api/purchase-orders/{id}                │ PUT    │ 修改采购订单                    │
 * │ 5  │ /api/purchase-orders/{id}                │ DELETE │ 删除采购订单                    │
 * │ 6  │ /api/purchase-orders/search              │ GET    │ 高级查询采购订单（多条件+分页）  │
 * │ 7  │ /api/purchase-orders/search-with-details │ GET    │ 高级查询采购订单（含明细子表）   │
 * │ 8  │ /api/purchase-orders/enabled             │ GET    │ 查询所有启用状态的采购订单       │
 * │ 9  │ /api/purchase-orders/{id}/status/{status}│ POST   │ 启用/停用采购订单               │
 * │ 10 │ /api/purchase-orders/{id}/confirm        │ POST   │ 确认采购：待采购→运输中（校验供应商必填，生成验收单）│
 * │ 11 │ /api/purchase-orders/{id}/void           │ POST   │ 作废：整单→已作废（联动验收单作废）│
 * │ 12 │ /api/purchase-orders/annual-statistics/export │ GET │ 货物验收表 Excel 导出（单sheet明细平铺，含表尾合计）│
 * │ 13 │ /api/purchase-orders/{id}/archive        │ POST   │ 归档：已入库/已结束→已归档（终态）│
 * └────┴──────────────────────────────────────────┴────────┴─────────────────────────────────┘
 */
@RestController
@RequestMapping("/api/purchase-orders")
public class PurchaseOrdersController extends BaseCrudController<PurchaseOrders, PurchaseOrders, Long> {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /**
     * 采购订单服务
     */
    @Autowired
    private PurchaseOrdersService purchaseOrdersService;

    /**
     * Jackson 序列化器，用于参数错误时返回统一 JSON 错误响应
     */
    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 货物验收单服务（导出接口路径保留在采购控制器下，导出逻辑由验收模块实现）
     */
    @Autowired
    private AcceptanceOrderService acceptanceOrderService;

    // endregion

    // region CRUD基础方法实现
    // ===================================
    // CRUD基础方法实现
    // ===================================

    @Override
    protected PagedResult<PurchaseOrders> getAllData(int pageIndex, int pageSize) {
        int safePageIndex = Math.max(0, pageIndex);
        int safePageSize = pageSize <= 0 ? 20 : Math.max(1, pageSize);

        PurchaseOrders purchaseOrders = new PurchaseOrders();
        Page<PurchaseOrders> pageResult = purchaseOrdersService.queryPurchaseOrders(purchaseOrders, null, 
                null, null, null, null, null, null, safePageIndex, safePageSize);

        PagedResult<PurchaseOrders> pagedResult = new PagedResult<>();
        pagedResult.setItems(pageResult.getRecords());
        pagedResult.setTotalCount(pageResult.getTotal());
        pagedResult.setPageIndex(safePageIndex);
        pagedResult.setPageSize((int) pageResult.getSize());

        return pagedResult;
    }

    @Override
    protected PurchaseOrders getDataById(Long id) {
        return purchaseOrdersService.getPurchaseOrderById(id);
    }

    @Override
    protected PurchaseOrders doCreate(PurchaseOrders purchaseOrders) {
        purchaseOrdersService.addPurchaseOrder(purchaseOrders);
        return purchaseOrders;
    }

    @Override
    protected PurchaseOrders doUpdate(Long id, PurchaseOrders purchaseOrders) {
        purchaseOrders.setId(id);
        purchaseOrdersService.updatePurchaseOrder(purchaseOrders);
        return purchaseOrders;
    }

    @Override
    protected boolean doDelete(Long id) {
        try {
            purchaseOrdersService.deletePurchaseOrder(id);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询采购订单（支持多条件 + 分页）
     *
     * 示例请求：
     * GET /api/purchase-orders/search?pageIndex=1&pageSize=20&keyword=CG2025&warehouse=原料库&status=1&processingDateStart=2026-01-01&processingDateEnd=2026-12-31
     *
     * @param purchaseOrders 查询条件（自动从query参数映射）
     * @param keyword 关键字（对采购编号、采购标题进行模糊匹配，可选）
     * @param processingDateStart 处理开始日期（可选，格式：yyyy-MM-dd）
     * @param processingDateEnd 处理结束日期（可选，格式：yyyy-MM-dd）
     * @param desiredDeliveryDateStart 期望到货开始日期（可选，格式：yyyy-MM-dd）
     * @param desiredDeliveryDateEnd 期望到货结束日期（可选，格式：yyyy-MM-dd）
     * @param expectedDeliveryDateStart 预计到货开始日期（可选，格式：yyyy-MM-dd）
     * @param expectedDeliveryDateEnd 预计到货结束日期（可选，格式：yyyy-MM-dd）
     * @param pageIndex 页码
     * @param pageSize 每页大小
     * @return PagedResult&lt;PurchaseOrders&gt; 分页查询结果
     */
    @GetMapping("/search")
    public PagedResult<PurchaseOrders> queryPurchaseOrders(PurchaseOrders purchaseOrders,
                                                           @RequestParam(required = false) String keyword,
                                                           @RequestParam(required = false) String processingDateStart,
                                                           @RequestParam(required = false) String processingDateEnd,
                                                           @RequestParam(required = false) String desiredDeliveryDateStart,
                                                           @RequestParam(required = false) String desiredDeliveryDateEnd,
                                                           @RequestParam(required = false) String expectedDeliveryDateStart,
                                                           @RequestParam(required = false) String expectedDeliveryDateEnd,
                                                           @RequestParam int pageIndex,
                                                           @RequestParam int pageSize) {
        // 页码从0开始的处理，确保不为负数
        int safePageIndex = Math.max(0, pageIndex);
        // 当pageSize<=0时，设置一个合理的默认值
        int safePageSize = pageSize <= 0 ? 20 : Math.max(1, pageSize);

        // 获取分页结果
        Page<PurchaseOrders> pageResult = purchaseOrdersService.queryPurchaseOrders(purchaseOrders, keyword, 
                processingDateStart, processingDateEnd, desiredDeliveryDateStart, desiredDeliveryDateEnd,
                expectedDeliveryDateStart, expectedDeliveryDateEnd, safePageIndex, safePageSize);

        // 转换为统一的PagedResult格式
        PagedResult<PurchaseOrders> pagedResult = new PagedResult<>();
        pagedResult.setItems(pageResult.getRecords());
        pagedResult.setTotalCount(pageResult.getTotal());
        pagedResult.setPageIndex(safePageIndex);
        pagedResult.setPageSize((int) pageResult.getSize());

        return pagedResult;
    }

    // endregion

    // region 带子表查询
    // ===================================
    // 带子表查询
    // ===================================

    /**
     * 高级查询采购订单（包含明细子表）
     *
     * 示例请求：
     * GET /api/purchase-orders/search-with-details?pageIndex=1&pageSize=20&keyword=CG2025&processingDateStart=2026-01-01&processingDateEnd=2026-12-31
     *
     * @param purchaseOrders 查询条件（自动从query参数映射）
     * @param keyword 关键字（对采购编号、采购标题进行模糊匹配，可选）
     * @param processingDateStart 处理开始日期（可选，格式：yyyy-MM-dd）
     * @param processingDateEnd 处理结束日期（可选，格式：yyyy-MM-dd）
     * @param desiredDeliveryDateStart 期望到货开始日期（可选，格式：yyyy-MM-dd）
     * @param desiredDeliveryDateEnd 期望到货结束日期（可选，格式：yyyy-MM-dd）
     * @param expectedDeliveryDateStart 预计到货开始日期（可选，格式：yyyy-MM-dd）
     * @param expectedDeliveryDateEnd 预计到货结束日期（可选，格式：yyyy-MM-dd）
     * @param pageIndex 页码
     * @param pageSize 每页大小
     * @return ApiResponse&lt;PagedResult&lt;PurchaseOrdersWithItemsDto&gt;&gt; 分页结果（包含明细）
     */
    @GetMapping("/search-with-details")
    public ApiResponse<PagedResult<PurchaseOrdersWithItemsDto>> searchWithDetails(PurchaseOrders purchaseOrders,
                                                                                    @RequestParam(required = false) String keyword,
                                                                                    @RequestParam(required = false) String processingDateStart,
                                                                                    @RequestParam(required = false) String processingDateEnd,
                                                                                    @RequestParam(required = false) String desiredDeliveryDateStart,
                                                                                    @RequestParam(required = false) String desiredDeliveryDateEnd,
                                                                                    @RequestParam(required = false) String expectedDeliveryDateStart,
                                                                                    @RequestParam(required = false) String expectedDeliveryDateEnd,
                                                                                    @RequestParam int pageIndex,
                                                                                    @RequestParam int pageSize) {
        try {
            int safePageIndex = Math.max(0, pageIndex);
            int safePageSize = pageSize <= 0 ? 20 : Math.max(1, pageSize);
            PagedResult<PurchaseOrdersWithItemsDto> result = purchaseOrdersService.searchWithDetails(purchaseOrders, keyword,
                    processingDateStart, processingDateEnd, desiredDeliveryDateStart, desiredDeliveryDateEnd,
                    expectedDeliveryDateStart, expectedDeliveryDateEnd, safePageIndex, safePageSize);
            return success(result);
        } catch (Exception ex) {
            return exception(ex, "查询失败");
        }
    }

    // endregion

    // region 特殊业务方法
    // ===================================
    // 特殊业务方法
    // ===================================

    /**
     * 查询所有启用状态的采购订单
     *
     * 示例请求：
     * GET /api/purchase-orders/enabled
     *
     * @return PagedResult&lt;PurchaseOrders&gt; 采购订单集合
     */
// @GetMapping("/enabled")
    public PagedResult<PurchaseOrders> getEnabledPurchaseOrders() {
        // 这里使用分页查询，但返回所有启用状态的采购订单
        PurchaseOrders purchaseOrders = new PurchaseOrders();
        purchaseOrders.setStatus(1); // 启用状态

        Page<PurchaseOrders> pageResult = purchaseOrdersService.queryPurchaseOrders(purchaseOrders, null, 
                null, null, null, null, null, null, 0, Integer.MAX_VALUE);

        PagedResult<PurchaseOrders> pagedResult = new PagedResult<>();
        pagedResult.setItems(pageResult.getRecords());
        pagedResult.setTotalCount(pageResult.getTotal());
        pagedResult.setPageIndex(0);
        pagedResult.setPageSize(pageResult.getRecords().size());

        return pagedResult;
    }

    /**
     * 确认采购（待采购 → 运输中，自动生成验收单）
     * <p>
     * 前置校验每条物料必须已填写供应商，否则返回错误；确认后订单变为"运输中"，
     * 并自动生成一条对应验收单（状态"运输中"）
     * </p>
     *
     * 示例请求：
     * POST /api/purchase-orders/1/confirm
     *
     * @param id 采购订单ID
     * @return ApiResponse&lt;Boolean&gt; 操作结果
     */
    @OperationLog(module = "采购订单", type = OperationType.UPDATE, desc = "确认采购",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @PostMapping("/{id}/confirm")
    public ApiResponse<Boolean> confirmPurchase(@PathVariable Long id) {
        try {
            purchaseOrdersService.confirmPurchase(id);
            return success(true, "确认采购成功，订单已变更为运输中并生成验收单");
        } catch (Exception e) {
            return exception(e, "确认采购");
        }
    }

    /**
     * 作废采购订单（整单 → 已作废，终态，联动验收单作废）
     *
     * 示例请求：
     * POST /api/purchase-orders/1/void
     *
     * @param id 采购订单ID
     * @return ApiResponse&lt;Boolean&gt; 操作结果
     */
    @OperationLog(module = "采购订单", type = OperationType.UPDATE, desc = "作废采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @PostMapping("/{id}/void")
    public ApiResponse<Boolean> voidPurchase(@PathVariable Long id) {
        try {
            purchaseOrdersService.voidPurchase(id);
            return success(true, "作废成功，订单已变更为已作废");
        } catch (Exception e) {
            return exception(e, "作废采购订单");
        }
    }

    /**
     * 归档采购订单（已入库/已结束 → 已归档，终态）
     * <p>
     * 仅"已入库"或"已结束"状态的订单可归档；已作废/已归档订单不可归档；
     * 归档后订单进入终态，不再被验收单状态同步回写覆盖
     * </p>
     *
     * 示例请求：
     * POST /api/purchase-orders/1/archive
     *
     * @param id 采购订单ID
     * @return ApiResponse&lt;Boolean&gt; 操作结果
     */
    @OperationLog(module = "采购订单", type = OperationType.UPDATE, desc = "归档采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @PostMapping("/{id}/archive")
    public ApiResponse<Boolean> archivePurchase(@PathVariable Long id) {
        try {
            purchaseOrdersService.archivePurchase(id);
            return success(true, "归档成功，订单已变更为已归档");
        } catch (Exception e) {
            return exception(e, "归档采购订单");
        }
    }

    /**
     * 启用/停用采购订单
     *
     * 示例请求：
     * POST /api/purchase-orders/1/status/1
     *
     * @param id 采购订单ID
     * @param status 状态：1启用，0停用
     * @return ApiResponse&lt;Boolean&gt; 操作结果
     */
    @OperationLog(module = "采购订单", type = OperationType.UPDATE, desc = "启停用采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @PostMapping("/{id}/status/{status}")
    public ApiResponse<Boolean> togglePurchaseOrderStatus(@PathVariable Long id, @PathVariable Object status) {
        try {
            PurchaseOrders purchaseOrders = purchaseOrdersService.getPurchaseOrderById(id);
            if (purchaseOrders != null) {
                purchaseOrders.setStatus(status);
                purchaseOrdersService.updatePurchaseOrder(purchaseOrders);
                return success(true, "状态更新成功");
            }
            return error("未找到对应的采购订单");
        } catch (Exception e) {
            return exception(e, "更新采购订单状态");
        }
    }

    // endregion

    // region 货物验收表导出
    // ===================================
    // 货物验收表导出
    // ===================================

    /**
     * 货物验收表 Excel 导出（单 sheet，明细平铺：一行一条验收明细并冗余所属验收单主单字段）
     * <p>
     * 数据范围：全部来源类型（采购入库/成品入库/直接入库/退货重发），包含已作废验收单。
     * 输出「货物验收表」单 sheet：加粗表头 → 明细数据行（26 列，末列为包装规格）→ 表尾合计行
     * （采购数量/到货数量/入库数量/金额），冻结首行并启用自动筛选。
     * 先在内存生成，参数校验失败时返回统一 JSON 错误（不污染下载头）
     * </p>
     *
     * 示例请求：
     * GET /api/purchase-orders/annual-statistics/export
     * GET /api/purchase-orders/annual-statistics/export?keyword=YS2026&status=已入库&startDate=2026-01-01&endDate=2026-12-31
     *
     * @param keyword   关键字（对验收单号、验收标题模糊匹配，可选）
     * @param status    验收单状态（精确匹配，可选）
     * @param startDate 开始日期（yyyy-MM-dd，按验收单创建时间过滤，可选）
     * @param endDate   结束日期（yyyy-MM-dd，按验收单创建时间过滤，可选）
     * @param response  HTTP 响应（成功时 Content-Type 为 xlsx，Content-Disposition 附件下载）
     */
    @GetMapping("/annual-statistics/export")
    public void exportAcceptanceForm(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            HttpServletResponse response) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            // 服务层先校验参数并生成（失败时尚未写响应，可安全回 JSON 错误）
            acceptanceOrderService.exportAcceptanceForm(keyword, status, startDate, endDate, buffer);

            String filename = "货物验收表_" + java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".xlsx";
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("Content-Disposition",
                    "attachment; filename*=UTF-8''" + URLEncoder.encode(filename, StandardCharsets.UTF_8));
            response.getOutputStream().write(buffer.toByteArray());
        } catch (IllegalArgumentException e) {
            writeExportError(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            if (!response.isCommitted()) {
                writeExportError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "导出失败: " + e.getMessage());
            }
        }
    }

    /**
     * 导出失败时写统一格式 JSON 错误响应
     *
     * @param response HTTP 响应
     * @param status   HTTP 状态码
     * @param message  错误消息
     */
    private void writeExportError(HttpServletResponse response, int status, String message) {
        try {
            response.reset();
            response.setStatus(status);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(
                    ApiResponse.errorResponse(status, message)));
        } catch (IOException ignored) {
            // 错误响应写入失败时忽略（客户端可能已断开）
        }
    }

    // endregion

    // region 操作日志标注
    // ===================================
    // 操作日志标注
    // ===================================

    /**
     * 新增采购订单（记录操作日志）
     *
     * @param entity 新增参数
     * @return 新增结果
     */
    @Override
    @OperationLog(module = "采购订单", type = OperationType.CREATE, desc = "新增采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#result.data.id")
    @PostMapping
    public ApiResponse<PurchaseOrders> create(@RequestBody PurchaseOrders entity) {
        return super.create(entity);
    }

    /**
     * 修改采购订单（记录操作日志）
     *
     * @param id     采购订单ID
     * @param entity 修改参数
     * @return 修改结果
     */
    @Override
    @OperationLog(module = "采购订单", type = OperationType.UPDATE, desc = "修改采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @PutMapping("/{id}")
    public ApiResponse<PurchaseOrders> update(@PathVariable Long id, @RequestBody PurchaseOrders entity) {
        return super.update(id, entity);
    }

    /**
     * 删除采购订单（记录操作日志）
     *
     * @param id 采购订单ID
     * @return 删除结果
     */
    @Override
    @OperationLog(module = "采购订单", type = OperationType.DELETE, desc = "删除采购订单",
            businessType = "PURCHASE_ORDER", businessId = "#id")
    @DeleteMapping("/{id}")
    public ApiResponse<Boolean> delete(@PathVariable Long id) {
        return super.delete(id);
    }

    // endregion

}
