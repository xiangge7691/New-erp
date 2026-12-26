package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.Production.ProcessTemplateRefreshResultDto;
import com.tonghui.erp.Common.Dto.Production.ProductionDurationSummaryDto;
import com.tonghui.erp.Data.Entity.WorkOrder;

import java.time.LocalDateTime;

/**
 * 工单服务接口
 * <p>
 * 提供工单相关的业务逻辑接口，包括工单的增删改查、
 * 工单编号自动生成、高级查询等功能
 * </p>
 */
public interface WorkOrderService extends IService<WorkOrder> {
    
    /**
     * 获取工单列表（分页）
     * @param pageRequestDto 分页请求参数
     * @return 分页结果
     */
    PagedResult<WorkOrder> getWorkOrderList(PageRequestDto pageRequestDto);

    /**
     * 添加工单
     * @param workOrder 工单信息
     * @return 是否添加成功
     */
    boolean addWorkOrder(WorkOrder workOrder);

    /**
     * 更新工单
     * @param workOrder 工单信息
     * @return 是否更新成功
     */
    boolean updateWorkOrder(WorkOrder workOrder);

    /**
     * 删除工单
     * @param workOrderId 工单ID
     * @return 是否删除成功
     */
    boolean deleteWorkOrder(Long workOrderId);

    /**
     * 根据ID获取工单
     * @param workOrderId 工单ID
     * @return 工单信息
     */
    WorkOrder getWorkOrderById(Long workOrderId);

    /**
     * 查询工单（支持多条件 + 分页 + 时间范围）
     * @param workOrder 查询条件
     * @param keyword 关键字（对工单编号、工单名称、制剂编码、制剂名称进行模糊匹配，可选）
     * @param createdTimeStart 创建时间起始
     * @param createdTimeEnd 创建时间结束
     * @param updatedTimeStart 更新时间起始
     * @param updatedTimeEnd 更新时间结束
     * @param configDateStart 配置日期起始
     * @param configDateEnd 配置日期结束
     * @param pageNum 页码
     * @param pageSize 每页大小
     * @return 分页结果
     */
    Page<WorkOrder> queryWorkOrders(WorkOrder workOrder,
                                    String keyword,
                                    LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                    LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                    LocalDateTime configDateStart, LocalDateTime configDateEnd,
                                    int pageNum, int pageSize);

    /**
     * 汇总当前筛选条件下的平均生产时间
     * <p>
     * 生产任务口径：配置日期 → 成品入库时间，仅统计有效生产用时，
     * 并按制剂维度拆分平均生产时间，统计范围不受分页影响
     * </p>
     *
     * @param workOrder        查询条件实体
     * @param keyword          关键字（对工单编号、工单名称、制剂编码、制剂名称、关联计划名称、关联计划编号模糊匹配）
     * @param createdTimeStart 创建时间起始值（含）
     * @param createdTimeEnd   创建时间结束值（含）
     * @param updatedTimeStart 更新时间起始值（含）
     * @param updatedTimeEnd   更新时间结束值（含）
     * @param configDateStart  配置日期起始值（含）
     * @param configDateEnd    配置日期结束值（含）
     * @return 平均生产时间汇总
     */
    ProductionDurationSummaryDto getProductionDurationSummary(WorkOrder workOrder,
                                                              String keyword,
                                                              LocalDateTime createdTimeStart, LocalDateTime createdTimeEnd,
                                                              LocalDateTime updatedTimeStart, LocalDateTime updatedTimeEnd,
                                                              LocalDateTime configDateStart, LocalDateTime configDateEnd);
    
    /**
     * 生成工单编号
     * @return 工单编号
     */
    String generateWorkOrderCode();

    /**
     * 查询生产中任务列表（供请检记录下拉选择）
     * <p>
     * 筛选状态为"生产中"的工单（configDate有值且configCompleteTime为空），
     * 支持按关键字模糊匹配工单编号/制剂编码/制剂名称
     * </p>
     *
     * @param keyword   关键字（可选，模糊匹配工单编号/制剂编码/制剂名称）
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页大小
     * @return 生产中任务分页结果
     */
    Page<WorkOrder> getInProgressWorkOrders(String keyword, int pageIndex, int pageSize);

    /**
     * 按出库类型筛选工单列表（供出库单关联生产任务下拉选择）
     * <p>
     * 销售出库：仅展示"已生产"及之后状态的工单（已生产、检验中、已检验、已放行、已入库、已归档），
     * 因为销售出库的成品必须已经生产完成。
     * 生产领料出库：仅展示"已生产"之前状态的工单（待生产、生产中），
     * 因为领料出库发生在生产过程中。
     * </p>
     *
     * @param outType   出库类型（销售出库/生产领料出库）
     * @param keyword   关键字（可选，模糊匹配工单编号/制剂编码/制剂名称）
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页大小
     * @return 符合条件的工单分页结果
     */
    Page<WorkOrder> getWorkOrdersByOutType(String outType, String keyword, int pageIndex, int pageSize);

    /**
     * 同步工单时间字段并重新计算状态
     * <p>
     * 当请检记录、检验记录、审核放行绑定了生产任务时，
     * 自动将对应时间回填到工单并触发状态流转。
     * 支持的时间字段：inspectionStart（检验开始时间）、inspectionEnd（检验结束时间）、
     * auditReleaseTime（审核放行时间）、inboundTime（入库时间）
     * </p>
     *
     * @param workOrderId 工单ID
     * @param timeField   要更新的时间字段名（inspectionStart/inspectionEnd/auditReleaseTime/inboundTime）
     * @param timeValue   时间值
     * @return 是否更新成功
     */
    boolean syncWorkOrderTime(Long workOrderId, String timeField, java.time.LocalDateTime timeValue);

    /**
     * 作废工单
     * <p>
     * 将工单状态设置为"作废"，作废后不可再进行其他操作
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 是否作废成功
     */
    boolean voidWorkOrder(Long workOrderId);

    /**
     * 归档工单
     * <p>
     * 将已入库（或已审核放行）的工单进行归档，设置归档时间为当前时间，
     * 工单状态自动流转为"已归档"，归档后不可再进行其他操作。
     * 仅"已入库"/"已放行"状态的工单可以归档。
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 是否归档成功
     */
    boolean archiveWorkOrder(Long workOrderId);

    /**
     * 按制剂最新工序模板刷新工单工序（仅管理员）
     * <p>
     * 仅未作废、未归档的工单可刷新；已填写的实际执行数据、排产数据、附件、绩效等均保留，
     * 详见 {@link com.tonghui.erp.Service.WorkOrderProcessExecutionService#refreshFromTemplate}
     * </p>
     *
     * @param workOrderId 工单ID
     * @return 刷新结果摘要
     */
    ProcessTemplateRefreshResultDto refreshProcessTemplate(Long workOrderId);
}
