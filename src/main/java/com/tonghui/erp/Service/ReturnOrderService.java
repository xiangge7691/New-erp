package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tonghui.erp.Common.Dto.Warehouse.AvailableOutOrderDto;
import com.tonghui.erp.Common.Dto.Warehouse.OutOrderMaterialDto;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnOrderCreateDto;
import com.tonghui.erp.Common.Dto.Warehouse.ReturnOrderDetailDto;
import com.tonghui.erp.Data.Entity.ReturnOrder;

import java.util.List;

/**
 * 退库单服务接口
 * <p>
 * 提供退库单分页查询、可退库出库单列表、出库单物料明细（含可退数量）查询，
 * 以及新增退库（校验可退额度、回增库存并生成退库流水）等业务功能
 * </p>
 */
public interface ReturnOrderService extends IService<ReturnOrder> {

    /**
     * 分页查询退库单列表
     *
     * @param keyword          搜索关键词（退库单号/出库单号/物料名称，可选）
     * @param startTime        创建时间起始（可选）
     * @param endTime          创建时间结束（可选）
     * @param returnPersonName 退库人姓名（可选，模糊匹配）
     * @param acceptorName     验收人姓名（可选，模糊匹配）
     * @param reviewerName     审核人姓名（可选，模糊匹配）
     * @param returnTimeStart  退库时间起始（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param returnTimeEnd    退库时间结束（可选，格式：yyyy-MM-dd HH:mm:ss）
     * @param status           退库单状态（可选：草稿/已完成/已取消）
     * @param pageIndex        页码（从0开始）
     * @param pageSize         每页数量
     * @return 分页结果（主表信息列表，含退库人/验收人/审核人/退库时间/状态）
     */
    Page<ReturnOrder> queryReturnOrders(String keyword, String startTime, String endTime,
                                        String returnPersonName, String acceptorName, String reviewerName,
                                        String returnTimeStart, String returnTimeEnd,
                                        String status, int pageIndex, int pageSize);

    /**
     * 获取可退库的出库单列表
     * <p>
     * 仅展示"生产领料出库"且仍有可退额度的出库单
     * </p>
     *
     * @return 可退库出库单列表（含可退总量）
     */
    List<AvailableOutOrderDto> getAvailableOutOrders();

    /**
     * 获取指定生产任务可退库的出库单列表
     * <p>
     * 仅返回该生产任务领料发料生成、且仍有可退额度的生产领料出库单
     * </p>
     *
     * @param workOrderId 生产任务ID
     * @return 可退库出库单列表（含可退总量）
     */
    List<AvailableOutOrderDto> getAvailableOutOrdersByWorkOrder(Long workOrderId);

    /**
     * 查询指定生产任务关联的退库单列表
     *
     * @param workOrderId 生产任务ID
     * @return 该生产任务关联的退库单列表（按创建时间倒序）
     */
    List<ReturnOrder> listByWorkOrder(Long workOrderId);

    /**
     * 获取出库单物料明细（含可退数量）
     *
     * @param outOrderNo 出库单号
     * @return 物料明细列表（含出库数量、已退数量、可退数量）
     */
    List<OutOrderMaterialDto> getOutOrderMaterials(String outOrderNo);

    /**
     * 新增退库单
     * <p>
     * 校验退库数量不超过可退数量后保存为草稿状态（草稿不回增库存），
     * 仅保存退库单主表与明细
     * </p>
     *
     * @param dto 退库请求（出库单号+明细）
     * @return 创建后的退库单（含单号与汇总数据，状态为草稿）
     */
    ReturnOrder createReturnOrder(ReturnOrderCreateDto dto);

    /**
     * 确认退库：草稿 → 已完成
     * <p>
     * 复核可退数量后按明细回增库存（原库存行不存在时按出库明细重建），
     * 生成退库流水，并将状态更新为已完成
     * </p>
     *
     * @param id 退库单ID
     * @return 确认后的退库单（状态为已完成）
     */
    ReturnOrder confirmReturnOrder(Long id);

    /**
     * 取消退库：草稿/已完成 → 已取消
     * <p>
     * 草稿取消仅释放可退额度；已完成取消还需扣减已回增的库存并写入调整流水
     * </p>
     *
     * @param id 退库单ID
     * @return 取消后的退库单（状态为已取消）
     */
    ReturnOrder cancelReturnOrder(Long id);

    /**
     * 查询退库单详情（含明细）
     *
     * @param id 退库单ID
     * @return 退库单详情（主表+明细）
     */
    ReturnOrderDetailDto getReturnOrderDetail(Long id);
}