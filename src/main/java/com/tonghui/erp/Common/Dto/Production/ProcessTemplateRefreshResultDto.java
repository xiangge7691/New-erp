package com.tonghui.erp.Common.Dto.Production;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 生产任务刷新工序模板结果
 * <p>
 * 按制剂最新工序模板同步工单工序（执行记录与排产计划行）后返回的变更摘要：
 * 新增工序、更新工序、删除的空白工序、以及因存在已填数据而保留的已移除工序。
 * </p>
 */
@Data
public class ProcessTemplateRefreshResultDto {

    /** 工单ID */
    private Long workOrderId;

    /** 工单编号（生产任务编号） */
    private String workOrderCode;

    /** 新增工序数 */
    private Integer addedCount = 0;

    /** 更新工序数（含顺序、模板字段变化） */
    private Integer updatedCount = 0;

    /** 删除的空白工序数（模板已移除且无任何已填数据） */
    private Integer deletedCount = 0;

    /** 保留的已移除工序数（模板已移除但存在已填/执行数据） */
    private Integer keptCount = 0;

    /** 新增工序名称列表 */
    private List<String> addedProcesses = new ArrayList<>();

    /** 更新工序名称列表 */
    private List<String> updatedProcesses = new ArrayList<>();

    /** 删除的空白工序名称列表 */
    private List<String> deletedProcesses = new ArrayList<>();

    /** 因存在数据而保留的已移除工序名称列表 */
    private List<String> keptProcesses = new ArrayList<>();

    /** 提示信息（如保留原因） */
    private List<String> warnings = new ArrayList<>();

    /** 操作结果说明 */
    private String message;
}
