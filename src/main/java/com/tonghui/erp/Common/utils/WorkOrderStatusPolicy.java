package com.tonghui.erp.Common.utils;

import com.tonghui.erp.Data.Entity.WorkOrder;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

/**
 * 工单状态策略
 * <p>
 * 集中承载工单当前状态词表、状态推导与“生产完成/在产”判定，避免状态字面量散落在各业务中：
 * <ul>
 *   <li>状态流转：待生产 → 生产中 → 已生产 → 检验中 → 已检验 → 已放行 → 已入库 → 已归档；
 *       实际业务链路为 检验 → 审核放行 → 成品入库 → 成品出库，审核放行通过后会自动补生成品入库单，
 *       入库完成后状态推进到“已入库”</li>
 *   <li>审核放行与成品入库同时有值时，按两个时间字段的先后取较晚的环节（入库时间不早于放行时间时视为已入库）</li>
 *   <li>成品入库即视为生产完成，成品出库属于入库后的后续环节，不计入在产批次</li>
 *   <li>异常/不合格/作废为终止状态，同样不计入在产批次</li>
 * </ul>
 * </p>
 */
public final class WorkOrderStatusPolicy {

    // region 状态词表
    // ===================================
    // 状态词表
    // ===================================

    /** 待生产（配置日期为空） */
    public static final String PENDING = "待生产";

    /** 生产中（配置日期有值、配置完成日期为空） */
    public static final String PRODUCING = "生产中";

    /** 已生产（配置完成日期有值） */
    public static final String PRODUCED = "已生产";

    /** 检验中（检验开始时间有值） */
    public static final String INSPECTING = "检验中";

    /** 已检验（检验完成时间有值） */
    public static final String INSPECTED = "已检验";

    /** 已入库（成品入库时间有值，审核放行后的后续环节，生产完成） */
    public static final String INBOUND = "已入库";

    /** 已放行（审核放行时间有值，成品入库之前） */
    public static final String RELEASED = "已放行";

    /** 已归档（归档时间有值，终态） */
    public static final String ARCHIVED = "已归档";

    /** 已完成（历史/兼容状态，视同生产完成） */
    public static final String COMPLETED = "已完成";

    /** 异常（终止状态） */
    public static final String ABNORMAL = "异常";

    /** 不合格（终止状态） */
    public static final String UNQUALIFIED = "不合格";

    /** 作废（终止状态） */
    public static final String VOIDED = "作废";

    /** 状态先后顺序，用于合并“库内状态”和“按日期推导状态”时取更靠后的一方 */
    private static final Map<String, Integer> STATUS_RANK = Map.of(
            PENDING, 0,
            PRODUCING, 1,
            PRODUCED, 2,
            INSPECTING, 3,
            INSPECTED, 4,
            RELEASED, 5,
            INBOUND, 6,
            ARCHIVED, 7);

    // endregion

    // region 判定规则
    // ===================================
    // 判定规则
    // ===================================

    /** 生产已完成状态：成品已入库及其后续环节 */
    private static final Set<String> PRODUCTION_DONE_STATUSES = Set.of(INBOUND, RELEASED, ARCHIVED, COMPLETED);

    /** 终止状态：异常/不合格/作废，既不算在产也不算生产完成 */
    private static final Set<String> TERMINAL_STATUSES = Set.of(ABNORMAL, UNQUALIFIED, VOIDED);

    /** 非在产状态：生产完成及各类终止状态 */
    private static final Set<String> NON_RUNNING_STATUSES = Set.of(
            INBOUND, RELEASED, ARCHIVED, COMPLETED, ABNORMAL, UNQUALIFIED, VOIDED);

    /**
     * 按时间字段推导工单状态
     * <p>
     * 状态流转规则（依据配置日期、配置完成日期、检验、放行、入库、归档时间）：
     * <ul>
     *   <li>待生产 - 配置日期为空</li>
     *   <li>生产中 - 配置日期有值 且 配置完成日期为空</li>
     *   <li>已生产 - 配置完成日期有值</li>
     *   <li>检验中 - 检验开始时间有值</li>
     *   <li>已检验 - 检验完成时间有值</li>
     *   <li>已放行 - 审核放行时间有值，且无入库时间或入库时间早于放行时间</li>
     *   <li>已入库 - 入库时间有值，且不早于审核放行时间（放行后自动入库）</li>
     *   <li>已归档 - 归档时间有值</li>
     * </ul>
     * 审核放行与成品入库按时间先后判定：审核放行通过会自动补生成品入库单，
     * 此时入库时间取放行时间（两者相等），状态应推进到“已入库”而不是停留在“已放行”。
     * </p>
     *
     * @param configDate         配置日期
     * @param configCompleteTime 配置完成日期
     * @param archiveTime        归档时间
     * @param inspectionStart    检验开始时间
     * @param inspectionEnd      检验完成时间
     * @param auditReleaseTime   审核放行时间
     * @param inboundTime        入库时间
     * @return 计算后的工单状态
     */
    public static String resolve(LocalDateTime configDate, LocalDateTime configCompleteTime,
                                 LocalDateTime archiveTime, LocalDateTime inspectionStart,
                                 LocalDateTime inspectionEnd, LocalDateTime auditReleaseTime,
                                 LocalDateTime inboundTime) {
        if (archiveTime != null) {
            return ARCHIVED;
        }
        // 放行与入库都有值时取较晚的环节；两者相等视为先放行后自动入库
        if (inboundTime != null && (auditReleaseTime == null || !inboundTime.isBefore(auditReleaseTime))) {
            return INBOUND;
        }
        if (auditReleaseTime != null) {
            return RELEASED;
        }
        if (inboundTime != null) {
            return INBOUND;
        }
        if (inspectionEnd != null) {
            return INSPECTED;
        }
        if (inspectionStart != null) {
            return INSPECTING;
        }
        if (configCompleteTime != null) {
            return PRODUCED;
        }
        if (configDate != null) {
            return PRODUCING;
        }
        return PENDING;
    }

    /**
     * 推导工单的有效状态
     * <p>
     * 终止状态（异常/不合格/作废）以库内值为准；其余状态按时间字段实时推导。
     * 库内状态对应的时间字段已回写时以推导结果为准（可纠正历史误判）；
     * 库内状态已推进但对应时间字段未回写时保留库内状态，避免回退。
     * </p>
     *
     * @param workOrder 工单
     * @return 有效状态；工单为空时返回 null
     */
    public static String effectiveStatus(WorkOrder workOrder) {
        if (workOrder == null) {
            return null;
        }
        String stored = workOrder.getCurrentStatus();
        if (stored != null && TERMINAL_STATUSES.contains(stored)) {
            return stored;
        }
        String derived = resolve(workOrder.getConfigDate(), workOrder.getConfigCompleteTime(),
                workOrder.getArchiveTime(), workOrder.getInspectionStart(), workOrder.getInspectionEnd(),
                workOrder.getAuditReleaseTime(), workOrder.getInboundTime());
        if (stored == null || stored.equals(derived) || hasStatusTimestamp(workOrder, stored)) {
            return derived;
        }
        // 历史数据：库内状态比日期推导更靠后，且该状态对应时间未回写时沿用库内状态
        Integer storedRank = STATUS_RANK.get(stored);
        Integer derivedRank = STATUS_RANK.get(derived);
        if (storedRank != null && derivedRank != null && storedRank > derivedRank) {
            return stored;
        }
        return derived;
    }

    /**
     * 判断库内状态对应的业务时间字段是否已有值
     *
     * @param workOrder 工单
     * @param status    库内状态
     * @return 对应时间字段有值返回 true
     */
    private static boolean hasStatusTimestamp(WorkOrder workOrder, String status) {
        return switch (status) {
            case PRODUCING -> workOrder.getConfigDate() != null;
            case PRODUCED -> workOrder.getConfigCompleteTime() != null;
            case INSPECTING -> workOrder.getInspectionStart() != null;
            case INSPECTED -> workOrder.getInspectionEnd() != null;
            case RELEASED -> workOrder.getAuditReleaseTime() != null;
            case INBOUND -> workOrder.getInboundTime() != null;
            case ARCHIVED -> workOrder.getArchiveTime() != null;
            default -> false;
        };
    }

    /**
     * 判断工单生产是否已完成
     * <p>成品入库即视为生产完成，审核放行、已归档及历史“已完成”同样视为完成。</p>
     *
     * @param status 工单当前状态
     * @return 生产已完成返回 true
     */
    public static boolean isProductionDone(String status) {
        return status != null && PRODUCTION_DONE_STATUSES.contains(status);
    }

    /**
     * 判断工单是否仍在产
     * <p>未入库且未进入异常/不合格/作废等终止状态时视为在产；状态为空时按在产兜底。</p>
     *
     * @param status 工单当前状态
     * @return 在产返回 true
     */
    public static boolean isRunning(String status) {
        return status == null || !NON_RUNNING_STATUSES.contains(status);
    }

    /**
     * 判断是否为终止状态（异常/不合格/作废）
     *
     * @param status 工单当前状态
     * @return 终止状态返回 true
     */
    public static boolean isTerminal(String status) {
        return status != null && TERMINAL_STATUSES.contains(status);
    }

    // endregion

    private WorkOrderStatusPolicy() {
    }
}
