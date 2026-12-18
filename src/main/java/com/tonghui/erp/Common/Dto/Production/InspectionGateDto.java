package com.tonghui.erp.Common.Dto.Production;

import lombok.Data;

/**
 * 工序中间品请检门禁信息
 * <p>
 * 用于生产任务/工序执行查询接口向前端透出工序的门禁状态：
 * <ul>
 *   <li>受控工序 A 所在行（stepOrder == 本行工序顺序）：A 未完成时 status=NOT_COMPLETED；
 *       A 完成后返回请检/检验状态用于提醒（NOT_REQUESTED/TESTING/FAILED/PASSED）；</li>
 *   <li>受控工序 A 之后的行（stepOrder 指向 A 的顺序，小于本行工序顺序）：
 *       前序受控工序已完成但未检验合格时 required=true、passed=false，用于阻断提示；
 *       已合格时 passed=true；前序受控工序尚未完成或无受控工序时返回 NOT_REQUIRED。</li>
 * </ul>
 * </p>
 */
@Data
public class InspectionGateDto {

    /** 是否需要门禁（含阻断或完成后提醒） */
    private Boolean required;

    /**
     * 门禁状态：
     * NOT_REQUIRED（无需门禁）/ NOT_COMPLETED（受控工序尚未完成）/
     * NOT_REQUESTED（受控工序已完成未请检）/ TESTING（检验中）/
     * PASSED（检验合格）/ FAILED（检验不合格）
     */
    private String status;

    /** 是否已放行/无阻断（受控工序未完成、无需门禁或检验合格时为 true） */
    private Boolean passed;

    /** 当前是否允许发起/重新发起中间品请检（受控工序已完成且未请检或不合格时为 true） */
    private Boolean requestable;

    /** 前端提醒文案（阻断时为阻断原因） */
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

    /**
     * 构造“无需门禁”的门禁信息
     *
     * @return 无需门禁的门禁信息（required=false、passed=true、status=NOT_REQUIRED）
     */
    public static InspectionGateDto notRequired() {
        InspectionGateDto dto = new InspectionGateDto();
        dto.setRequired(false);
        dto.setPassed(true);
        dto.setRequestable(false);
        dto.setStatus("NOT_REQUIRED");
        return dto;
    }
}
