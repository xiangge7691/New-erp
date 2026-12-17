package com.tonghui.erp.Common.Dto.Production;

import lombok.Data;

/**
 * 工序中间品请检门禁信息
 * <p>
 * 用于生产任务/工序执行查询接口向前端透出某道工序的门禁状态，
 * 前端据此展示提醒并禁用未放行工序的执行操作；后端写入执行记录时以同样口径做强校验。
 * </p>
 */
@Data
public class InspectionGateDto {

    /** 是否需要门禁（该工序或之前存在受控工序） */
    private Boolean required;

    /**
     * 门禁状态：
     * NOT_REQUIRED（无需门禁）/ NOT_REQUESTED（未请检）/
     * TESTING（检验中）/ PASSED（检验合格）/ FAILED（检验不合格）
     */
    private String status;

    /** 是否已放行（可执行） */
    private Boolean passed;

    /** 前端提醒文案（不通过时为阻断原因） */
    private String message;

    /** 阻断/关联的受控工序类型ID */
    private Long processTypeId;

    /** 阻断/关联的受控工序名称 */
    private String processName;

    /** 阻断/关联的受控工序顺序 */
    private Integer stepOrder;

    /** 对应的检验任务ID */
    private Long taskId;

    /** 对应的检验任务号 */
    private String taskCode;

    /** 对应的请检单ID */
    private Long requestId;

    /** 对应的请检单编号 */
    private String requestCode;

    /** 对应的检验记录编号（已出结论时） */
    private String inspectionCode;

    /** 检验结论（合格/不合格/待检，已出结论时） */
    private String conclusion;
}
