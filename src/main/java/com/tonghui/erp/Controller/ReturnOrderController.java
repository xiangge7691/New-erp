package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Constants.OperationType;
import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.annotation.OperationLog;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Warehouse.AvailableOutOrderDto;
import com.tonghui.erp.Common.Dto.Warehouse.OutOrderMaterialDto;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnOrderCreateDto;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnOrderDetailDto;
import com.tonghui.erp.Data.Entity.ReturnOrder;
import com.tonghui.erp.Service.ReturnOrderService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 退库管理控制器
 * <p>
 * 提供退库单列表查询、可退库出库单/出库明细查询、
 * 新增退库（校验可退额度、回增库存并生成退库流水）及退库单详情查询
 * </p>
 *
 * 接口清单：
 * ┌────┬───────────────────────────────────────────────────────┬────────┬─────────────────────────────────┐
 * │ #  │ 接口                                                  │ 方法   │ 说明                            │
 * ├────┼───────────────────────────────────────────────────────┼────────┼─────────────────────────────────┤
 * │ 1  │ /api/warehouse/return-orders                          │ GET    │ 查询退库单列表（分页）          │
 * │ 2  │ /api/warehouse/return-orders/available-out-orders     │ GET    │ 获取可退库的出库单列表          │
 * │ 3  │ /api/warehouse/return-orders/out-order-materials/{no} │ GET    │ 获取出库单物料明细（含可退数量）│
 * │ 4  │ /api/warehouse/return-orders                          │ POST   │ 新增退库单（草稿，不归库存）    │
 * │ 5  │ /api/warehouse/return-orders/{id}                     │ GET    │ 查询退库单详情                  │
 * │ 6  │ /api/warehouse/return-orders/by-work-order/{id}       │ GET    │ 查询生产任务关联的退库单列表    │
 * │ 7  │ /api/warehouse/return-orders/{id}/confirm             │ POST   │ 确认退库（草稿→已完成，入库存） │
 * │ 8  │ /api/warehouse/return-orders/{id}/cancel              │ POST   │ 取消退库（已完成需回滚库存）    │
 * └────┴───────────────────────────────────────────────────────┴────────┴─────────────────────────────────┘
 */
@RestController
@RequestMapping("/api/warehouse/return-orders")
public class ReturnOrderController extends BaseController {

    // region 服务依赖注入
    // ===================================
    // 服务依赖注入
    // ===================================

    /**
     * 退库单服务
     */
    @Autowired
    private ReturnOrderService returnOrderService;

    // endregion

    // region 查询接口
    // ===================================
    // 查询接口
    // ===================================

    /**
     * 查询退库单列表（分页，支持关键词搜索）
     *
     * 示例请求：
     * GET /api/warehouse/return-orders?keyword=TK-20260817&pageIndex=0&pageSize=20
     * GET /api/warehouse/return-orders?returnPersonName=张三&acceptorName=李四&reviewerName=王五&returnTimeStart=2026-10-01 00:00:00&returnTimeEnd=2026-10-31 23:59:59&status=草稿&pageIndex=0&pageSize=20
     *
     * @param keyword          搜索关键词（退库单号/出库单号/物料名称，可选）
     * @param startTime        创建时间起始（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param endTime          创建时间结束（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param returnPersonName 退库人姓名（可选，模糊匹配）
     * @param acceptorName     验收人姓名（可选，模糊匹配）
     * @param reviewerName     审核人姓名（可选，模糊匹配）
     * @param returnTimeStart  退库时间起始（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param returnTimeEnd    退库时间结束（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param status           退库单状态（可选：草稿/已完成/已取消）
     * @param pageIndex        页码（从0开始）
     * @param pageSize         每页数量（默认20）
     * @return ApiResponse&lt;PagedResult&lt;ReturnOrder&gt;&gt; 分页结果（主表信息列表，含退库人/验收人/审核人/退库时间/状态）
     */
    @GetMapping
    public ApiResponse<PagedResult<ReturnOrder>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(required = false) String returnPersonName,
            @RequestParam(required = false) String acceptorName,
            @RequestParam(required = false) String reviewerName,
            @RequestParam(required = false) String returnTimeStart,
            @RequestParam(required = false) String returnTimeEnd,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int pageIndex,
            @RequestParam(defaultValue = "20") int pageSize) {
        try {
            int safePageIndex = Math.max(0, pageIndex);
            int safePageSize = pageSize <= 0 ? 20 : Math.max(1, pageSize);

            Page<ReturnOrder> page = returnOrderService.queryReturnOrders(
                    keyword, startTime, endTime,
                    returnPersonName, acceptorName, reviewerName,
                    returnTimeStart, returnTimeEnd, status,
                    safePageIndex, safePageSize);

            PagedResult<ReturnOrder> result = new PagedResult<>();
            result.setItems(page.getRecords());
            result.setTotalCount(page.getTotal());
            result.setPageIndex(safePageIndex);
            result.setPageSize(safePageSize);
            return success(result);
        } catch (Exception ex) {
            return exception(ex, "查询退库单列表");
        }
    }

    /**
     * 获取可退库的出库单列表
     * <p>
     * 仅展示"生产领料出库"且仍有可退额度的出库单；
     * 传入 workOrderId 时仅返回该生产任务领料发料生成的出库单
     * </p>
     *
     * 示例请求：
     * GET /api/warehouse/return-orders/available-out-orders
     * GET /api/warehouse/return-orders/available-out-orders?workOrderId=462
     *
     * @param workOrderId 生产任务ID（可选，传入时按生产任务过滤）
     * @return ApiResponse&lt;List&lt;AvailableOutOrderDto&gt;&gt; 可退库出库单列表（含可退总量、可退物料分类拼接串）
     */
    @GetMapping("/available-out-orders")
    public ApiResponse<List<AvailableOutOrderDto>> availableOutOrders(
            @RequestParam(required = false) Long workOrderId) {
        try {
            if (workOrderId != null) {
                return success(returnOrderService.getAvailableOutOrdersByWorkOrder(workOrderId));
            }
            return success(returnOrderService.getAvailableOutOrders());
        } catch (Exception ex) {
            return exception(ex, "获取可退库出库单");
        }
    }

    /**
     * 查询指定生产任务关联的退库单列表
     *
     * 示例请求：
     * GET /api/warehouse/return-orders/by-work-order/462
     *
     * @param workOrderId 生产任务ID
     * @return ApiResponse&lt;List&lt;ReturnOrder&gt;&gt; 该生产任务关联的退库单列表（按创建时间倒序）
     */
    @GetMapping("/by-work-order/{workOrderId}")
    public ApiResponse<List<ReturnOrder>> listByWorkOrder(@PathVariable Long workOrderId) {
        try {
            return success(returnOrderService.listByWorkOrder(workOrderId));
        } catch (Exception ex) {
            return exception(ex, "查询生产任务退库单");
        }
    }

    /**
     * 获取出库单物料明细（含可退数量）
     *
     * 示例请求：
     * GET /api/warehouse/return-orders/out-order-materials/CK-20260701-001
     *
     * @param outOrderNo 出库单号（路径参数）
     * @return ApiResponse&lt;List&lt;OutOrderMaterialDto&gt;&gt; 物料明细列表（含出库数量、已退数量、可退数量）
     */
    @GetMapping("/out-order-materials/{outOrderNo}")
    public ApiResponse<List<OutOrderMaterialDto>> outOrderMaterials(@PathVariable String outOrderNo) {
        try {
            return success(returnOrderService.getOutOrderMaterials(outOrderNo));
        } catch (Exception ex) {
            return exception(ex, "获取出库单物料明细");
        }
    }

    /**
     * 查询退库单详情（含明细）
     *
     * 示例请求：
     * GET /api/warehouse/return-orders/1
     *
     * @param id 退库单ID
     * @return ApiResponse&lt;ReturnOrderDetailDto&gt; 退库单详情（主表+明细）
     */
    @GetMapping("/{id}")
    public ApiResponse<ReturnOrderDetailDto> detail(@PathVariable Long id) {
        try {
            return success(returnOrderService.getReturnOrderDetail(id));
        } catch (Exception ex) {
            return exception(ex, "查询退库单详情");
        }
    }

    // endregion

    // region 新增退库
    // ===================================
    // 新增退库
    // ===================================

    /**
     * 新增退库单（草稿）
     * <p>
     * 校验退库数量不超过可退数量（出库数量-已退数量）后保存为草稿状态，
     * 草稿不归库存；确认退库（草稿→已完成）时才回增库存并生成退库流水
     * </p>
     *
     * 示例请求：
     * POST /api/warehouse/return-orders
     * Content-Type: application/json
     * {
     *   "outOrderNo": "CK-20260701-001",
     *   "remark": "生产余料退回",
     *   "returnRoom": "一车间退料间",
     *   "outerPackageCheck": "合格",
     *   "appearanceCheck": "合格",
     *   "returnPersonName": "张三",
     *   "acceptorName": "李四",
     *   "reviewerName": "王五",
     *   "returnTime": "2026-10-27 10:30:00",
     *   "items": [
     *     {
     *       "inventoryKey": "Y0084_原料仓_HG20260501",
     *       "returnQuantity": 0.300
     *     }
     *   ]
     * }
     *
     * @param dto 退库请求体：
     *            <ul>
     *              <li>outOrderNo：关联出库单号（必填）</li>
     *              <li>remark：备注（可选）</li>
     *              <li>returnRoom：退料间（可选，退料存放位置）</li>
     *              <li>status：退库单状态（可选：草稿/已完成，为空默认草稿；传已完成时创建即回增库存）</li>
     *              <li>outerPackageCheck：外包装检查（可选，合格/不合格，为空默认合格）</li>
     *              <li>appearanceCheck：性状检查（可选，合格/不合格，为空默认合格）</li>
     *              <li>returnPersonName：退库人姓名（可选，前端下拉选择）</li>
     *              <li>acceptorName：验收人姓名（可选，前端下拉选择）</li>
     *              <li>reviewerName：审核人姓名（可选，前端下拉选择）</li>
     *              <li>returnTime：退库时间（可选，格式 yyyy-MM-dd HH:mm:ss，为空默认当前时间）</li>
     *              <li>items：退库物料明细（必填），每项含 inventoryKey（库存标识：编码_仓库_批号）与 returnQuantity（本次退库数量，必须大于0且不超过可退数量）</li>
     *            </ul>
     * @return ApiResponse&lt;ReturnOrder&gt; 创建后的退库单（含单号与汇总数据）
     */
    @OperationLog(module = "退货单", type = OperationType.CREATE, desc = "新增退货单",
            businessType = "RETURN_ORDER", businessId = "#result.data.id")
    @PostMapping
    public ApiResponse<ReturnOrder> create(@RequestBody ReturnOrderCreateDto dto) {
        try {
            ReturnOrder order = returnOrderService.createReturnOrder(dto);
            return success(order, "已完成".equals(order.getStatus()) ? "退库成功，库存已更新" : "退库单已保存为草稿");
        } catch (Exception ex) {
            return exception(ex, "新增退库单");
        }
    }

    // endregion

    // region 状态流转
    // ===================================
    // 状态流转
    // ===================================

    /**
     * 确认退库：草稿 → 已完成
     * <p>
     * 复核可退数量后按明细回增库存（原库存行不存在时按出库明细重建），
     * 生成退库流水，并将状态更新为已完成
     * </p>
     *
     * 示例请求：
     * POST /api/warehouse/return-orders/1/confirm
     *
     * @param id 退库单ID
     * @return ApiResponse&lt;ReturnOrder&gt; 确认后的退库单（状态为已完成）
     */
    @OperationLog(module = "退货单", type = OperationType.UPDATE, desc = "确认退库",
            businessType = "RETURN_ORDER", businessId = "#id")
    @PostMapping("/{id}/confirm")
    public ApiResponse<ReturnOrder> confirm(@PathVariable Long id) {
        try {
            ReturnOrder order = returnOrderService.confirmReturnOrder(id);
            return success(order, "退库确认成功，库存已更新");
        } catch (Exception ex) {
            return exception(ex, "确认退库");
        }
    }

    /**
     * 取消退库：草稿/已完成 → 已取消
     * <p>
     * 草稿取消仅释放可退额度，不涉及库存；已完成取消会扣减已回增的库存并写入调整流水
     * </p>
     *
     * 示例请求：
     * POST /api/warehouse/return-orders/1/cancel
     *
     * @param id 退库单ID
     * @return ApiResponse&lt;ReturnOrder&gt; 取消后的退库单（状态为已取消）
     */
    @OperationLog(module = "退货单", type = OperationType.UPDATE, desc = "取消退库",
            businessType = "RETURN_ORDER", businessId = "#id")
    @PostMapping("/{id}/cancel")
    public ApiResponse<ReturnOrder> cancel(@PathVariable Long id) {
        try {
            ReturnOrder order = returnOrderService.cancelReturnOrder(id);
            return success(order, "退库单已取消");
        } catch (Exception ex) {
            return exception(ex, "取消退库");
        }
    }

    // endregion
}