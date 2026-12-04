package com.tonghui.erp.Common.utils;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.ProcessType;
import com.tonghui.erp.Data.Entity.Unit;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.PreparationProcessTemplateMapper;
import com.tonghui.erp.Data.mapper.ProcessTypeMapper;
import com.tonghui.erp.Data.mapper.UnitMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 成品计量单位解析工具
 * <p>
 * 背景：preparation.unit_name 与 production_plan.unit_name 在系统中存的是
 * 委托单位/制剂所属单位（医院名称），不能作为计量单位使用；
 * 成品（制剂）本身没有独立的计量单位字段。
 * </p>
 * <p>
 * 解析顺序：
 * 1. 制剂工序模板中「包装」工序（process_type.process_code = PACKAGING）配置的计量单位（如 盒）；
 * 2. 兼容历史数据：制剂单位名称本身是 unit 表中已登记的计量单位时采用；
 * 3. 都无法确定时返回 null（前端按空值展示，不写入医院名称）。
 * </p>
 */
@Component
public class FinishedGoodsUnitResolver {

    // region 常量定义
    // ===================================
    // 常量定义
    // ===================================

    /** 包装工序编码（process_type.process_code） */
    private static final String PACKAGING_PROCESS_CODE = "PACKAGING";

    // endregion

    // region 依赖注入与构造函数
    // ===================================
    // 依赖注入与构造函数
    // ===================================

    /** 制剂工序模板数据访问层，取包装工序配置的单位 */
    private final PreparationProcessTemplateMapper templateMapper;

    /** 工序类型数据访问层，用于识别包装工序 */
    private final ProcessTypeMapper processTypeMapper;

    /** 计量单位数据访问层，单位ID转名称、校验历史单位名称 */
    private final UnitMapper unitMapper;

    /** 制剂数据访问层，回退读取制剂单位名称 */
    private final PreparationMapper preparationMapper;

    /**
     * 构造函数注入依赖
     *
     * @param templateMapper     制剂工序模板数据访问层
     * @param processTypeMapper  工序类型数据访问层
     * @param unitMapper         计量单位数据访问层
     * @param preparationMapper  制剂数据访问层
     */
    public FinishedGoodsUnitResolver(PreparationProcessTemplateMapper templateMapper,
                                     ProcessTypeMapper processTypeMapper,
                                     UnitMapper unitMapper,
                                     PreparationMapper preparationMapper) {
        this.templateMapper = templateMapper;
        this.processTypeMapper = processTypeMapper;
        this.unitMapper = unitMapper;
        this.preparationMapper = preparationMapper;
    }

    // endregion

    // region 单位解析
    // ===================================
    // 单位解析
    // ===================================

    /**
     * 解析单个制剂的成品计量单位
     *
     * @param preparationId 制剂ID，可为空
     * @return 计量单位名称（如 盒），无法解析时返回 null
     */
    public String resolve(Long preparationId) {
        if (preparationId == null) {
            return null;
        }
        return resolveBatch(Collections.singletonList(preparationId)).get(preparationId);
    }

    /**
     * 批量解析制剂的成品计量单位
     *
     * @param preparationIds 制剂ID集合
     * @return 制剂ID到计量单位名称的映射，无法解析的制剂不在映射中
     */
    public Map<Long, String> resolveBatch(Collection<Long> preparationIds) {
        Map<Long, String> result = new HashMap<>();
        if (preparationIds == null || preparationIds.isEmpty()) {
            return result;
        }
        List<Long> ids = preparationIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            return result;
        }

        // 1. 优先取工序模板中「包装」工序的单位
        Map<Long, Long> packagingUnitIdByPrep = loadPackagingUnitIds(ids);
        Set<Long> unitIds = new HashSet<>(packagingUnitIdByPrep.values());
        if (!unitIds.isEmpty()) {
            Map<Long, String> unitNameById = unitMapper.selectBatchIds(unitIds).stream()
                    .filter(u -> StringUtils.hasText(u.getUnitName()))
                    .collect(Collectors.toMap(Unit::getUnitId, Unit::getUnitName, (a, b) -> a));
            packagingUnitIdByPrep.forEach((prepId, unitId) -> {
                String unitName = unitNameById.get(unitId);
                if (StringUtils.hasText(unitName)) {
                    result.put(prepId, unitName);
                }
            });
        }

        // 2. 未配置包装工序时，回退到制剂单位名称（仅当其确为已登记的计量单位）
        List<Long> unresolvedIds = ids.stream()
                .filter(id -> !result.containsKey(id))
                .collect(Collectors.toList());
        if (!unresolvedIds.isEmpty()) {
            result.putAll(resolveFromPreparationUnitName(unresolvedIds));
        }
        return result;
    }

    /**
     * 查询各制剂「包装」工序配置的单位ID
     *
     * @param preparationIds 制剂ID集合
     * @return 制剂ID到包装工序单位ID的映射（未配置包装工序的制剂不在映射中）
     */
    private Map<Long, Long> loadPackagingUnitIds(List<Long> preparationIds) {
        Map<Long, Long> result = new HashMap<>();
        // 工序模板软删除由 MyBatis-Plus 全局过滤，未配置单位的模板无需参与
        List<PreparationProcessTemplate> templates = templateMapper.selectList(
                new QueryWrapper<PreparationProcessTemplate>()
                        .in("preparation_id", preparationIds)
                        .isNotNull("unit_id"));
        if (templates.isEmpty()) {
            return result;
        }
        Set<Long> processTypeIds = templates.stream()
                .map(PreparationProcessTemplate::getProcessTypeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (processTypeIds.isEmpty()) {
            return result;
        }
        Set<Long> packagingTypeIds = processTypeMapper.selectBatchIds(processTypeIds).stream()
                .filter(pt -> PACKAGING_PROCESS_CODE.equals(pt.getProcessCode()))
                .map(pt -> pt.getProcessId() == null ? null : pt.getProcessId().longValue())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (packagingTypeIds.isEmpty()) {
            return result;
        }
        templates.forEach(t -> {
            if (t.getPreparationId() != null && t.getUnitId() != null
                    && packagingTypeIds.contains(t.getProcessTypeId())
                    && !result.containsKey(t.getPreparationId())) {
                result.put(t.getPreparationId(), t.getUnitId());
            }
        });
        return result;
    }

    /**
     * 从制剂单位名称回退解析计量单位
     * <p>
     * 仅当制剂单位名称能在 unit 表中匹配到已登记的计量单位时才采用，
     * 避免把委托单位（医院名称）误当计量单位
     * </p>
     *
     * @param preparationIds 待解析的制剂ID集合
     * @return 制剂ID到计量单位名称的映射
     */
    private Map<Long, String> resolveFromPreparationUnitName(List<Long> preparationIds) {
        Map<Long, String> result = new HashMap<>();
        List<Preparation> preparations = preparationMapper.selectBatchIds(preparationIds);
        List<String> unitNames = preparations.stream()
                .map(Preparation::getUnitName)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        if (unitNames.isEmpty()) {
            return result;
        }
        Set<String> validUnitNames = unitMapper.selectList(
                        new QueryWrapper<Unit>().in("unit_name", unitNames)).stream()
                .map(Unit::getUnitName)
                .filter(StringUtils::hasText)
                .collect(Collectors.toSet());
        preparations.forEach(p -> {
            Optional.ofNullable(p.getUnitName())
                    .filter(validUnitNames::contains)
                    .ifPresent(name -> result.put(p.getPreparationId(), name));
        });
        return result;
    }

    // endregion
}
