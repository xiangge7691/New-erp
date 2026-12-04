package com.tonghui.erp.Service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tonghui.erp.Common.Config.JwtConfig;
import com.tonghui.erp.Common.Constants.BizFileType;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.Dto.PreparationOptionDto;
import com.tonghui.erp.Common.Dto.PreparationWithDetailsDto;
import com.tonghui.erp.Data.Entity.Preparation;
import com.tonghui.erp.Data.Entity.PreparationDocument;
import com.tonghui.erp.Data.Entity.PreparationFormula;
import com.tonghui.erp.Data.Entity.PreparationProcessTemplate;
import com.tonghui.erp.Data.Entity.ProductionUnit;
import com.tonghui.erp.Data.Entity.Stock;
import com.tonghui.erp.Data.mapper.PreparationDocumentMapper;
import com.tonghui.erp.Data.mapper.PreparationFormulaMapper;
import com.tonghui.erp.Data.mapper.PreparationMapper;
import com.tonghui.erp.Data.mapper.PreparationProcessTemplateMapper;
import com.tonghui.erp.Data.mapper.ProductionUnitMapper;
import com.tonghui.erp.Data.mapper.StockMapper;
import com.tonghui.erp.Service.PreparationDocumentService;
import com.tonghui.erp.Service.PreparationFormulaService;
import com.tonghui.erp.Service.PreparationProcessTemplateService;
import com.tonghui.erp.Service.PreparationService;
import com.tonghui.erp.Service.BusinessFileService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import com.tonghui.erp.Common.utils.FinishedGoodsUnitResolver;
import com.tonghui.erp.Common.utils.JwtHelper;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.stream.Collectors;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import com.tonghui.erp.Common.utils.JwtHelper;

@Service
public class PreparationServiceImpl extends ServiceImpl<PreparationMapper, Preparation> implements PreparationService {

    @Autowired
    private JwtConfig jwtConfig;

    @Autowired
    private PreparationFormulaMapper preparationFormulaMapper;

    @Autowired
    private PreparationDocumentMapper preparationDocumentMapper;

    @Autowired
    private PreparationProcessTemplateMapper preparationProcessTemplateMapper;

    @Autowired
    private PreparationFormulaService preparationFormulaService;

    @Autowired
    private PreparationDocumentService preparationDocumentService;

    @Autowired
    private PreparationProcessTemplateService preparationProcessTemplateService;

    @Autowired
    private ProductionUnitMapper productionUnitMapper;

    @Autowired
    private StockMapper stockMapper;

    /** 业务附件服务（删除制剂时解绑附件关系） */
    @Autowired
    private BusinessFileService businessFileService;

    /** 成品计量单位解析工具，取包装工序配置的计量单位 */
    @Autowired
    private FinishedGoodsUnitResolver finishedGoodsUnitResolver;

    @Override
    public PagedResult<Preparation> getPreparationList(PageRequestDto pageRequestDto) {
        Page<Preparation> page = new Page<>(pageRequestDto.getPageIndex(), pageRequestDto.getPageSize());
        Page<Preparation> preparationPage = this.baseMapper.selectPage(page, null);

        PagedResult<Preparation> pagedResult = new PagedResult<>();
        pagedResult.setItems(preparationPage.getRecords());
        pagedResult.setTotalCount(preparationPage.getTotal());
        pagedResult.setPageIndex(pageRequestDto.getPageIndex());
        pagedResult.setPageSize(pageRequestDto.getPageSize());
        
        return pagedResult;
    }

    // region 基础操作
    // ===================================
    // 基础操作
    // ===================================

    /**
     * 新增制剂
     * <p>如果状态为1，则自动为每个启用的生产单位创建库存记录</p>
     *
     * @param preparation 制剂实体
     */
    @Override
    @Transactional
    public void addPreparation(Preparation preparation) {
        // 预计成本价必填且不可为负
        checkEstimatedCostPrice(preparation.getEstimatedCostPrice());
        // 制剂编码唯一性校验（活动记录重复则报错，同编码软删除记录被物理清理）
        checkPreparationCodeUnique(preparation.getPreparationCode(), null);

        this.baseMapper.insert(preparation);

        // 如果状态为1，为每个启用的生产单位创建库存记录
        if (preparation.getStatus() != null && preparation.getStatus() == 1) {
            createStockRecordsForAllProdUnits(preparation);
        }
    }

    /**
     * 校验制剂编码唯一性
     * <p>
     * 规则：活动记录（is_deleted=0）已占用同编码时报错；
     * 同编码的软删除记录会被物理清理，以释放数据库唯一索引 uk_preparation_code（允许复用编码）。
     * 编码为空时不做限制。
     * </p>
     *
     * @param preparationCode 待校验的制剂编码
     * @param excludeId       排除的制剂ID（新增时传null，修改时传当前制剂ID）
     */
    private void checkPreparationCodeUnique(String preparationCode, Long excludeId) {
        if (preparationCode == null || preparationCode.isEmpty()) {
            return;
        }

        // 查询活动记录中是否已占用该编码
        QueryWrapper<Preparation> wrapper = new QueryWrapper<>();
        wrapper.eq("preparation_code", preparationCode);
        Preparation sameCodePreparation = baseMapper.selectOne(wrapper);
        if (sameCodePreparation != null && !sameCodePreparation.getPreparationId().equals(excludeId)) {
            throw new RuntimeException("制剂编码已存在");
        }

        // 清理同编码的软删除记录（物理删除，释放唯一索引）
        baseMapper.physicalDeleteByPreparationCode(preparationCode);
    }

    /**
     * 为所有启用的生产单位创建该制剂的库存记录
     *
     * @param preparation 已插入的制剂实体
     */
    private void createStockRecordsForAllProdUnits(Preparation preparation) {
        // 查询所有启用且未删除的生产单位
        QueryWrapper<ProductionUnit> puWrapper = new QueryWrapper<>();
        puWrapper.eq("prod_unit_status", 1);
        puWrapper.eq("is_deleted", 0);
        List<ProductionUnit> prodUnits = productionUnitMapper.selectList(puWrapper);

        if (prodUnits.isEmpty()) {
            return;
        }

        // 为每个生产单位创建库存记录
        LocalDateTime now = LocalDateTime.now();
        java.time.LocalDate today = java.time.LocalDate.now();
        String batchNumber = "AUTO_" + today.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "_" + preparation.getPreparationId();

        for (ProductionUnit pu : prodUnits) {
            Stock stock = new Stock();
            stock.setProdUnitId(pu.getProdUnitId());
            stock.setItemType("preparation");
            stock.setItemId(preparation.getPreparationId());
            stock.setItemCode(preparation.getPreparationCode());
            stock.setItemName(preparation.getPreparationName());
            stock.setCategoryName("制剂");
            // 成品计量单位取包装工序配置的单位；preparation.unit_name 存的是委托单位（医院），不能当计量单位
            String unitName = finishedGoodsUnitResolver.resolve(preparation.getPreparationId());
            stock.setUnitName(unitName != null ? unitName : "个");
            stock.setQuantity(java.math.BigDecimal.ZERO);
            stock.setBatchNumber(batchNumber);
            stock.setProductionDate(today);
            stock.setExpiryDate(today.plusYears(5));
            stock.setStorageLocation("");
            stock.setRemark("");
            stock.setStockStatus(1);
            stock.setIsDeleted(0);
            stock.setVersion(1);
            stock.setCreatedBy(preparation.getCreatedBy());
            stock.setUpdatedBy(preparation.getUpdatedBy());
            stock.setCreatedTime(now);
            stock.setUpdatedTime(now);
            stockMapper.insert(stock);
        }
    }

    /**
     * 更新制剂
     *
     * @param preparation 制剂实体
     */
    @Override
    public void updatePreparation(Preparation preparation) {
        // 预计成本价必填且不可为负
        checkEstimatedCostPrice(preparation.getEstimatedCostPrice());
        // 制剂编码唯一性校验（排除自身，含软删除记录清理）
        checkPreparationCodeUnique(preparation.getPreparationCode(), preparation.getPreparationId());

        this.baseMapper.updateById(preparation);
    }

    /**
     * 校验预计成本价
     * <p>预计成本价必填且不可为负数（存量 NULL 数据不在此处校验，仅在新增/修改时拦截）。</p>
     *
     * @param estimatedCostPrice 预计成本价
     */
    private void checkEstimatedCostPrice(BigDecimal estimatedCostPrice) {
        if (estimatedCostPrice == null) {
            throw new RuntimeException("预计成本价不能为空");
        }
        if (estimatedCostPrice.signum() < 0) {
            throw new RuntimeException("预计成本价不能为负数");
        }
    }

    /**
     * 删除制剂
     *
     * @param preparationId 制剂ID
     */
    @Override
    @Transactional
    public void deletePreparation(Long preparationId) {
        deleteWithDetails(preparationId);
    }

    // endregion

    // region 查询操作
    // ===================================
    // 查询操作
    // ===================================

    /**
     * 根据ID查询制剂
     *
     * @param preparationId 制剂ID
     * @return 制剂实体
     */
    @Override
    public Preparation getPreparationById(Long preparationId) {
        return this.baseMapper.selectById(preparationId);
    }

    /**
     * 根据编码查询制剂
     *
     * @param preparationCode 制剂编码
     * @return 制剂实体
     */
    @Override
    public Preparation getPreparationByCode(String preparationCode) {
        QueryWrapper<Preparation> wrapper = new QueryWrapper<>();
        wrapper.like("preparation_code", preparationCode);
        return this.baseMapper.selectOne(wrapper);
    }

    /**
     * 查询所有启用状态的制剂
     *
     * @return 制剂集合
     */
    @Override
    public List<Preparation> getEnabledPreparations() {
        QueryWrapper<Preparation> wrapper = new QueryWrapper<>();
        wrapper.eq("status", 1);
        return this.baseMapper.selectList(wrapper);
    }

    /**
     * 查询所有制剂
     *
     * @return 制剂集合
     */
    @Override
    public List<Preparation> getAllPreparations() {
        return this.baseMapper.selectList(null);
    }

    /**
     * 查询制剂采购下拉选项
     * <p>返回制剂基础信息及注册批件、委托配制批件的期限与过期状态标识（已过期/未过期/未添加），
     * 供采购/生产计划模块下拉选择使用</p>
     *
     * @param keyword      关键字（模糊匹配制剂编码或制剂品名，可选）
     * @param expiryStatus 过期状态过滤（按注册批件状态：EXPIRED 已过期 / VALID 未过期 / UNSET 未添加，可选）
     * @param status       制剂启用状态过滤：1启用/0禁用（可选）
     * @return 制剂下拉选项集合
     */
    @Override
    public List<PreparationOptionDto> listPurchaseOptions(String keyword, String expiryStatus, Integer status) {
        QueryWrapper<Preparation> wrapper = new QueryWrapper<>();
        // 关键字：同时匹配制剂编码与制剂品名
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("preparation_code", kw).or().like("preparation_name", kw));
        }
        if (status != null) {
            wrapper.eq("status", status);
        }
        wrapper.orderByAsc("preparation_code");
        List<Preparation> preparations = this.baseMapper.selectList(wrapper);

        LocalDate today = LocalDate.now();
        List<PreparationOptionDto> options = new ArrayList<>();
        for (Preparation preparation : preparations) {
            PreparationOptionDto dto = new PreparationOptionDto();
            dto.setPreparationId(preparation.getPreparationId());
            dto.setPreparationCode(preparation.getPreparationCode());
            dto.setPreparationName(preparation.getPreparationName());
            dto.setSpec(preparation.getSpec());
            dto.setProcessAttr(preparation.getProcessAttr());
            dto.setUnitName(preparation.getUnitName());
            dto.setProducer(preparation.getProducer());
            dto.setStatus(preparation.getStatus());
            dto.setApprovalExpiryDate(preparation.getApprovalExpiryDate());
            dto.setCommissionedApprovalExpiryDate(preparation.getCommissionedApprovalExpiryDate());
            // 计算注册批件与委托配制批件的过期状态标识
            applyExpiryStatus(dto, today);
            applyCommissionedExpiryStatus(dto, today);
            // 过期状态过滤（内存中计算后筛选，按注册批件状态）
            if (StringUtils.hasText(expiryStatus)
                    && !expiryStatus.equalsIgnoreCase(dto.getExpiryStatus())) {
                continue;
            }
            options.add(dto);
        }
        return options;
    }

    /**
     * 根据注册批件期限计算并填充过期状态标识
     *
     * @param dto   制剂下拉选项
     * @param today 当前日期
     */
    private void applyExpiryStatus(PreparationOptionDto dto, LocalDate today) {
        ExpiryStatus status = computeExpiryStatus(dto.getApprovalExpiryDate(), today);
        dto.setExpiryStatus(status.status());
        dto.setExpiryStatusText(status.statusText());
        dto.setRemainingDays(status.remainingDays());
    }

    /**
     * 根据委托配制批件期限计算并填充过期状态标识
     *
     * @param dto   制剂下拉选项
     * @param today 当前日期
     */
    private void applyCommissionedExpiryStatus(PreparationOptionDto dto, LocalDate today) {
        ExpiryStatus status = computeExpiryStatus(dto.getCommissionedApprovalExpiryDate(), today);
        dto.setCommissionedExpiryStatus(status.status());
        dto.setCommissionedExpiryStatusText(status.statusText());
        dto.setCommissionedRemainingDays(status.remainingDays());
    }

    /**
     * 计算指定批件期限相对当天的过期状态
     * <p>
     * 期限为空视为未添加（UNSET，不视为过期）；已过期时剩余天数为负数
     * </p>
     *
     * @param expiry 批件有效期截止日期（可为空）
     * @param today  当前日期
     * @return 过期状态计算结果（状态标识、中文描述、剩余天数）
     */
    private ExpiryStatus computeExpiryStatus(LocalDate expiry, LocalDate today) {
        if (expiry == null) {
            return new ExpiryStatus(PreparationOptionDto.STATUS_UNSET, "未添加", null);
        }
        int remainingDays = (int) ChronoUnit.DAYS.between(today, expiry);
        if (expiry.isBefore(today)) {
            return new ExpiryStatus(PreparationOptionDto.STATUS_EXPIRED, "已过期", remainingDays);
        }
        return new ExpiryStatus(PreparationOptionDto.STATUS_VALID, "未过期", remainingDays);
    }

    /**
     * 批件过期状态计算结果（内部承载）
     *
     * @param status        过期状态标识
     * @param statusText    过期状态中文描述
     * @param remainingDays 距过期剩余天数（未添加时为空）
     */
    private record ExpiryStatus(String status, String statusText, Integer remainingDays) {}

    // endregion

    // region 高级查询
    // ===================================
    // 高级查询
    // ===================================

    /**
     * 高级查询制剂（支持分页）
     *
     * @param preparation 查询条件
     * @param pageNum     页码
     * @param pageSize    每页大小
     * @return 分页结果
     */
    @Override
    public Page<Preparation> queryPreparations(Preparation preparation, int pageNum, int pageSize) {
        // 如果pageNum和pageSize都为-1，则返回所有数据
        boolean returnAll = (pageNum == -1 && pageSize == -1);
        
        QueryWrapper<Preparation> wrapper = new QueryWrapper<>();

        // 关键字查询（同时匹配制剂编码和制剂名称）
        if (StringUtils.hasText(preparation.getKeyword())) {
            String keyword = preparation.getKeyword().trim();
            wrapper.and(w -> w
                    .like("preparation_code", keyword)
                    .or()
                    .like("preparation_name", keyword)
            );
        }

        if (preparation.getPreparationId() != null) {
            wrapper.eq("preparation_id", preparation.getPreparationId());
        }
        if (StringUtils.hasText(preparation.getPreparationCode())) {
            // 构造不连续子串匹配模式，在每个字符之间插入%
            StringBuilder patternBuilder = new StringBuilder();
            for (char c : preparation.getPreparationCode().toCharArray()) {
                patternBuilder.append(c).append("%");
            }
            String pattern = patternBuilder.toString();
            wrapper.like("preparation_code", pattern);
        }

        if (StringUtils.hasText(preparation.getPreparationName())) {
            wrapper.like("preparation_name", preparation.getPreparationName().trim());
        }
        if (StringUtils.hasText(preparation.getSpec())) {
            wrapper.like("spec", preparation.getSpec().trim());
        }
        if (StringUtils.hasText(preparation.getProcessAttr())) {
            wrapper.eq("process_attr", preparation.getProcessAttr().trim());
        }
        if (StringUtils.hasText(preparation.getPackageSpec())) {
            wrapper.eq("package_spec", preparation.getPackageSpec().trim());
        }
        if (StringUtils.hasText(preparation.getDosageCategory())) {
            wrapper.eq("dosage_category", preparation.getDosageCategory().trim());
        }
        if (StringUtils.hasText(preparation.getDosageName())) {
            wrapper.eq("dosage_name", preparation.getDosageName().trim());
        }
        if (preparation.getStatus() != null) {
            wrapper.eq("status", preparation.getStatus());
        }
        // 创建时间范围查询
        if (preparation.getCreatedTimeStart() != null) {
            wrapper.ge("created_time", preparation.getCreatedTimeStart());
        }
        if (preparation.getCreatedTimeEnd() != null) {
            wrapper.le("created_time", preparation.getCreatedTimeEnd());
        }
        // 更新时间范围查询
        if (preparation.getUpdatedTimeStart() != null) {
            wrapper.ge("updated_time", preparation.getUpdatedTimeStart());
        }
        if (preparation.getUpdatedTimeEnd() != null) {
            wrapper.le("updated_time", preparation.getUpdatedTimeEnd());
        }
        
        // 添加单位名称过滤条件
        if (StringUtils.hasText(preparation.getUnitName())) {
            wrapper.like("unit_name", preparation.getUnitName());
        }
        
        // 添加生产商过滤条件
        if (StringUtils.hasText(preparation.getProducer())) {
            wrapper.like("producer", preparation.getProducer());
        }
        
        // 添加制剂备案过滤条件
        if (StringUtils.hasText(preparation.getRecordInfo())) {
            wrapper.like("record_info", preparation.getRecordInfo());
        }
        
        // 添加功能主治过滤条件
        if (StringUtils.hasText(preparation.getFunctionMain())) {
            wrapper.like("function_main", preparation.getFunctionMain());
        }
        
        // 添加制法过滤条件
        if (StringUtils.hasText(preparation.getMethod())) {
            wrapper.like("method", preparation.getMethod());
        }

        // 默认按照制剂编码倒序排列
        wrapper.orderByDesc("preparation_code");

        // 如果需要返回所有数据
        if (returnAll) {
            List<Preparation> allResults = this.baseMapper.selectList(wrapper);
            Page<Preparation> page = new Page<>();
            page.setRecords(allResults);
            page.setTotal(allResults.size());
            page.setCurrent(1);
            page.setSize(allResults.size());
            return page;
        } else {
            // 处理正常的分页情况
            // 将页码从0开始转换为1开始
            int actualPageNum = pageNum + 1;
            // 当pageSize<=0时，设置一个合理的默认值
            int actualPageSize = pageSize <= 0 ? 20 : Math.max(1, pageSize);
            
            Page<Preparation> page = new Page<>(actualPageNum, actualPageSize);
            return this.baseMapper.selectPage(page, wrapper);
        }
    }

    @Override
    public PagedResult<PreparationWithDetailsDto> searchWithDetails(Preparation preparation, int pageNum, int pageSize) {
        Page<Preparation> parentPage = queryPreparations(preparation, pageNum, pageSize);
        List<Preparation> parents = parentPage.getRecords();

        PagedResult<PreparationWithDetailsDto> result = new PagedResult<>();
        if (parents.isEmpty()) {
            result.setItems(List.of());
            result.setTotalCount(parentPage.getTotal());
            result.setPageIndex(pageNum);
            result.setPageSize(pageSize);
            return result;
        }

        List<Long> parentIds = parents.stream().map(Preparation::getPreparationId).collect(Collectors.toList());

        QueryWrapper<PreparationFormula> formulaWrapper = new QueryWrapper<>();
        formulaWrapper.in("preparation_id", parentIds);
        List<PreparationFormula> allFormulas = preparationFormulaMapper.selectList(formulaWrapper);
        Map<Long, List<PreparationFormula>> formulasMap = allFormulas.stream()
                .collect(Collectors.groupingBy(PreparationFormula::getPreparationId));

        QueryWrapper<PreparationDocument> docWrapper = new QueryWrapper<>();
        docWrapper.in("preparation_id", parentIds);
        List<PreparationDocument> allDocs = preparationDocumentMapper.selectList(docWrapper);
        Map<Long, List<PreparationDocument>> docsMap = allDocs.stream()
                .collect(Collectors.groupingBy(PreparationDocument::getPreparationId));

        QueryWrapper<PreparationProcessTemplate> templateWrapper = new QueryWrapper<>();
        templateWrapper.in("preparation_id", parentIds);
        List<PreparationProcessTemplate> allTemplates = preparationProcessTemplateMapper.selectList(templateWrapper);
        Map<Long, List<PreparationProcessTemplate>> templatesMap = allTemplates.stream()
                .collect(Collectors.groupingBy(PreparationProcessTemplate::getPreparationId));

        List<PreparationWithDetailsDto> dtos = parents.stream().map(parent -> {
            PreparationWithDetailsDto dto = new PreparationWithDetailsDto();
            BeanUtils.copyProperties(parent, dto);
            dto.setFormulas(formulasMap.getOrDefault(parent.getPreparationId(), List.of()));
            dto.setDocuments(docsMap.getOrDefault(parent.getPreparationId(), List.of()));
            dto.setProcessTemplates(templatesMap.getOrDefault(parent.getPreparationId(), List.of()));
            return dto;
        }).collect(Collectors.toList());

        result.setItems(dtos);
        result.setTotalCount(parentPage.getTotal());
        result.setPageIndex(pageNum);
        result.setPageSize(pageSize);
        return result;
    }

    /**
     * 从安全上下文中获取当前用户ID
     * 
     * @return 当前用户ID，如果无法获取则返回null
     */
    private Long getCurrentUserId() {
        try {
            // 直接从Security上下文获取认证信息
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            
            if (authentication != null && authentication.isAuthenticated() && !"anonymousUser".equals(authentication.getPrincipal())) {
                // 检查是否是UsernamePasswordAuthenticationToken类型
                if (authentication instanceof UsernamePasswordAuthenticationToken) {
                    UsernamePasswordAuthenticationToken authToken = (UsernamePasswordAuthenticationToken) authentication;
                    Object principal = authToken.getPrincipal();
                    
                    // 如果principal是字符串形式的用户ID
                    if (principal instanceof String) {
                        try {
                            return Long.valueOf((String) principal);
                        } catch (NumberFormatException e) {
                            // 不是有效的数字格式
                        }
                    }
                    // 如果principal是数字
                    else if (principal instanceof Long) {
                        return (Long) principal;
                    }
                    else if (principal instanceof Integer) {
                        return ((Integer) principal).longValue();
                    }
                }
                
                // 尝试从details中获取用户信息
                Object details = authentication.getDetails();
                if (details != null) {
                    // 根据实际实现情况处理details
                }
                
                // 最后尝试从credentials获取
                Object credentials = authentication.getCredentials();
                if (credentials instanceof String) {
                    String token = (String) credentials;
                    // 从JWT token中解析用户ID
                    String userIdStr = JwtHelper.getUserIdFromToken(token, jwtConfig.getSecretKey());
                    if (userIdStr != null && !userIdStr.isEmpty()) {
                        try {
                            return Long.parseLong(userIdStr);
                        } catch (NumberFormatException e) {
                            // 解析失败
                        }
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        
        // 为了确保功能正常，暂时返回默认用户ID 1
        // 实际部署时应移除此行并确保能正确获取用户ID
        return null;
    }
    // endregion

    // region 带子表的保存与删除
    // ===================================
    // 带子表的保存与删除
    // ===================================

    /**
     * 一键保存制剂及所有子表
     * <p>在同一事务中保存主表和所有子表（处方、工序模版、文档）</p>
     *
     * @param dto 制剂及子表数据
     */
    @Override
    @Transactional
    public void saveWithDetails(PreparationWithDetailsDto dto) {
        if (dto.getPreparationId() == null) {
            addPreparation(dto);
        } else {
            updatePreparation(dto);
        }
        Long prepId = dto.getPreparationId();

        preparationFormulaService.batchSave(prepId, dto.getFormulas());
        preparationProcessTemplateService.batchSave(prepId, dto.getProcessTemplates());
        preparationDocumentService.batchSave(prepId, dto.getDocuments());
    }

    /**
     * 删除制剂及所有子表
     * <p>先删除子表，再删除主表</p>
     *
     * @param preparationId 制剂ID
     */
    @Override
    @Transactional
    public void deleteWithDetails(Long preparationId) {
        QueryWrapper<PreparationFormula> fw = new QueryWrapper<>();
        fw.eq("preparation_id", preparationId);
        preparationFormulaMapper.delete(fw);

        QueryWrapper<PreparationProcessTemplate> tw = new QueryWrapper<>();
        tw.eq("preparation_id", preparationId);
        preparationProcessTemplateMapper.delete(tw);

        QueryWrapper<PreparationDocument> dw = new QueryWrapper<>();
        dw.eq("preparation_id", preparationId);
        preparationDocumentMapper.delete(dw);

        // 解绑续展文件与普通附件，避免制剂删除后留下孤儿关系
        businessFileService.unbindAll(BizFileType.PREPARATION_RENEWAL.getCode(), preparationId, 0L, null);
        businessFileService.unbindAll(BizFileType.PREPARATION.getCode(), preparationId, 0L, null);

        this.removeById(preparationId);
    }

    /**
     * 获取制剂详情（含所有子表）
     *
     * @param preparationId 制剂ID
     * @return 制剂及子表数据，不存在则返回null
     */
    @Override
    public PreparationWithDetailsDto getWithDetails(Long preparationId) {
        Preparation prep = this.getById(preparationId);
        if (prep == null) {
            return null;
        }

        PreparationWithDetailsDto dto = new PreparationWithDetailsDto();
        BeanUtils.copyProperties(prep, dto);

        QueryWrapper<PreparationFormula> fw = new QueryWrapper<>();
        fw.eq("preparation_id", preparationId);
        dto.setFormulas(preparationFormulaMapper.selectList(fw));

        QueryWrapper<PreparationProcessTemplate> tw = new QueryWrapper<>();
        tw.eq("preparation_id", preparationId).orderByAsc("step_order");
        dto.setProcessTemplates(preparationProcessTemplateMapper.selectList(tw));

        QueryWrapper<PreparationDocument> dw = new QueryWrapper<>();
        dw.eq("preparation_id", preparationId).orderByDesc("created_time");
        dto.setDocuments(preparationDocumentMapper.selectList(dw));

        return dto;
    }

    // endregion
}
