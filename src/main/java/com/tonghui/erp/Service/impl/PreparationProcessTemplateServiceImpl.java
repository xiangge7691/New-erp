package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.utils.PreparationTemplateValidator;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.WorkOrderProcessPlan;
import com.tonghui.erp.Data.mapper.PreparationProcessTemplateMapper;
import com.tonghui.erp.Data.mapper.WorkOrderProcessPlanMapper;
import com.tonghui.erp.Service.PreparationProcessTemplateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 制剂工序模版服务实现类
 * <p>
 * 实现PreparationProcessTemplateService接口，提供制剂工序模版相关的业务逻辑处理，
 * 包括根据制剂ID查询模版列表、批量保存模版等功能的具体实现
 * </p>
 *
 */
@Service
public class PreparationProcessTemplateServiceImpl extends ServiceImpl<PreparationProcessTemplateMapper, PreparationProcessTemplate> implements PreparationProcessTemplateService {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /**
     * 工序模板关联校验器（配置室/设备ID校验与规范化）
     */
    @Autowired
    private PreparationTemplateValidator preparationTemplateValidator;

    /**
     * 排产计划 Mapper（模板门禁配置变更时同步未完结工单的排产快照）
     */
    @Autowired
    private WorkOrderProcessPlanMapper workOrderProcessPlanMapper;

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据制剂ID查询工序模版列表
     * <p>按工序顺序升序排列</p>
     *
     * @param preparationId 制剂ID
     * @return 该制剂关联的所有工序模版列表
     */
    @Override
    public List<PreparationProcessTemplate> findByPreparationId(Long preparationId) {
        QueryWrapper<PreparationProcessTemplate> wrapper = new QueryWrapper<>();
        wrapper.eq("preparation_id", preparationId)
               .orderByAsc("step_order");
        return list(wrapper);
    }

    // endregion

    // region 批量操作
    // ===================================
    // 批量操作
    // ===================================

    /**
     * 批量保存工序模版
     * <p>
     * 使用事务保证数据一致性。为支持按行附件（file_info.business_id = template_id），
     * 采用原地更新保留ID的策略：入参中携带 templateId 且属于该制剂的已有行执行更新（ID不变），
     * 无 templateId 的行新增，数据库中未被入参覆盖的既有行被删除。
     * 保存前统一校验配置室/设备关联（设备必填、房间由设备带出、名称兜底唯一解析）。
     * </p>
     *
     * @param preparationId 制剂ID
     * @param templates     工序模版列表（已有行须携带原 templateId，可为null或空列表将清空所有模版）
     * @throws IllegalArgumentException 配置室/设备关联校验不通过
     */
    @Override
    @Transactional
    public void batchSave(Long preparationId, List<PreparationProcessTemplate> templates) {
        // 查询该制剂现有模版（用于保留ID与计算被移除行）
        Map<Long, PreparationProcessTemplate> existingMap = findByPreparationId(preparationId).stream()
                .collect(Collectors.toMap(PreparationProcessTemplate::getTemplateId, t -> t, (a, b) -> a));
        Set<Long> incomingIds = new HashSet<>();
        List<PreparationProcessTemplate> toInsert = new ArrayList<>();

        if (templates != null && !templates.isEmpty()) {
            for (PreparationProcessTemplate template : templates) {
                template.setPreparationId(preparationId);
                // 中间品请检门禁开关缺省为否；检验项目空白视为未配置
                if (template.getRequireIntermediateInspection() == null) {
                    template.setRequireIntermediateInspection(0);
                }
                if (!StringUtils.hasText(template.getIntermediateInspectionItems())) {
                    template.setIntermediateInspectionItems(null);
                }
                // 校验并规范化配置室、设备关联（设备必填、房间由设备带出、名称兜底解析）
                preparationTemplateValidator.validateAndNormalize(template);
                // 已有行：按 ID 原地更新，保留 template_id（附件可继续按行定位）
                if (template.getTemplateId() != null && existingMap.containsKey(template.getTemplateId())) {
                    incomingIds.add(template.getTemplateId());
                    updateById(template);
                    // 检验项目允许清空（updateById 会忽略 null 字段），显式更新一次
                    lambdaUpdate()
                            .eq(PreparationProcessTemplate::getTemplateId, template.getTemplateId())
                            .set(PreparationProcessTemplate::getIntermediateInspectionItems,
                                    template.getIntermediateInspectionItems())
                            .update();
                    // 模板门禁配置变更后，同步未完结工单的排产计划快照，保证在建工单按新配置执行
                    syncGateConfigToActivePlans(template);
                } else {
                    // 新增行：清空 ID 交由自增生成
                    template.setTemplateId(null);
                    toInsert.add(template);
                }
            }
            if (!toInsert.isEmpty()) {
                // 逐条写入，保证数据变更日志能记录每一行新增
                for (PreparationProcessTemplate template : toInsert) {
                    save(template);
                    syncGateConfigToActivePlans(template);
                }
            }
        }

        // 被移除的既有行物理删除（入参中不存在的行）
        List<Long> removedIds = existingMap.keySet().stream()
                .filter(id -> !incomingIds.contains(id))
                .collect(Collectors.toList());
        for (Long removedId : removedIds) {
            // 逐行删除并记录变更历史
            baseMapper.physicalDeleteById(removedId);
        }
    }

    /**
     * 将模板的中间品请检门禁配置同步到未完结工单的排产计划快照
     * <p>只同步待生产/生产中的工单，不影响已放行/已入库/已归档/作废的历史工单；
     * 同步内容为门禁开关与默认检验项目。</p>
     *
     * @param template 已保存的工序模板
     */
    private void syncGateConfigToActivePlans(PreparationProcessTemplate template) {
        if (template == null || template.getTemplateId() == null) {
            return;
        }
        workOrderProcessPlanMapper.update(null, new UpdateWrapper<WorkOrderProcessPlan>()
                .eq("template_id", template.getTemplateId())
                .inSql("work_order_id",
                        "SELECT work_order_id FROM work_order WHERE is_deleted = 0"
                                + " AND current_status IN ('待生产', '生产中')")
                .set("require_intermediate_inspection",
                        template.getRequireIntermediateInspection() == null
                                ? 0 : template.getRequireIntermediateInspection())
                .set("intermediate_inspection_items", template.getIntermediateInspectionItems()));
    }

    // endregion
}
