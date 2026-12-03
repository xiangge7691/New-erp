package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Data.Entity.DocTemplate;
import com.tonghui.erp.Data.Entity.DocTemplateVersion;
import com.tonghui.erp.Data.mapper.DocTemplateMapper;
import com.tonghui.erp.Data.mapper.DocTemplateVersionMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Word 记录模板服务
 * <p>
 * 模板与版本分离：草稿可反复保存，发布后版本冻结；
 * 记录实例引用具体版本，保证后续验签可追溯。
 * </p>
 */
@Service
public class DocTemplateService {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private DocTemplateMapper templateMapper;

    @Autowired
    private DocTemplateVersionMapper versionMapper;

    @Autowired
    private ObjectMapper objectMapper;

    // endregion

    // region 查询
    // ===================================
    // 查询
    // ===================================

    /**
     * 分页查询模板
     */
    public PagedResult<DocTemplate> page(PageRequestDto request, String keyword) {
        Page<DocTemplate> page = PagedResult.toMybatisPage(request);
        LambdaQueryWrapper<DocTemplate> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(DocTemplate::getName, keyword)
                    .or().like(DocTemplate::getCode, keyword));
        }
        wrapper.orderByDesc(DocTemplate::getTemplateId);
        return PagedResult.fromPage(templateMapper.selectPage(page, wrapper), request);
    }

    /**
     * 模板详情（模板 + 当前版本）
     */
    public DocDtos.TemplateDetail detail(Long templateId) {
        DocTemplate template = requireTemplate(templateId);
        DocTemplateVersion version = null;
        if (template.getCurrentVersionId() != null) {
            version = versionMapper.selectById(template.getCurrentVersionId());
        }
        if (version == null) {
            version = latestVersion(templateId);
        }
        DocDtos.TemplateDetail detail = new DocDtos.TemplateDetail();
        detail.setTemplate(template);
        detail.setVersion(version);
        return detail;
    }

    /**
     * 版本列表
     */
    public List<DocTemplateVersion> versions(Long templateId) {
        return versionMapper.selectList(new LambdaQueryWrapper<DocTemplateVersion>()
                .eq(DocTemplateVersion::getTemplateId, templateId)
                .orderByDesc(DocTemplateVersion::getVersionNo));
    }

    /**
     * 获取已发布版本（创建记录时使用）
     */
    public DocTemplateVersion requirePublishedVersion(Long templateId) {
        DocTemplate template = requireTemplate(templateId);
        if (!"PUBLISHED".equals(template.getStatus()) || template.getCurrentVersionId() == null) {
            throw new IllegalArgumentException("模板尚未发布，不能创建记录");
        }
        DocTemplateVersion version = versionMapper.selectById(template.getCurrentVersionId());
        if (version == null) {
            throw new IllegalArgumentException("模板当前版本不存在");
        }
        return version;
    }

    // endregion

    // region 维护
    // ===================================
    // 维护
    // ===================================

    /**
     * 创建模板草稿
     */
    @Transactional(rollbackFor = Exception.class)
    public DocDtos.TemplateDetail create(DocDtos.TemplateSave dto) {
        validateSave(dto);
        Long exists = templateMapper.selectCount(new LambdaQueryWrapper<DocTemplate>()
                .eq(DocTemplate::getCode, dto.getCode()));
        if (exists != null && exists > 0) {
            throw new IllegalArgumentException("模板编码已存在：" + dto.getCode());
        }

        DocTemplate template = new DocTemplate();
        template.setCode(dto.getCode());
        template.setName(dto.getName());
        template.setCategory(dto.getCategory());
        template.setRemark(dto.getRemark());
        template.setSourceFileId(dto.getSourceFileId());
        template.setStatus("DRAFT");
        template.setIsDeleted(0);
        template.setVersion(0);
        templateMapper.insert(template);

        DocTemplateVersion version = new DocTemplateVersion();
        version.setTemplateId(template.getTemplateId());
        version.setVersionNo(1);
        version.setSourceFileId(dto.getSourceFileId());
        version.setHtml(dto.getHtml());
        version.setConfigJson(dto.getConfigJson());
        version.setPageJson(dto.getPageJson());
        version.setStatus("DRAFT");
        version.setIsDeleted(0);
        version.setVersion(0);
        versionMapper.insert(version);

        return detail(template.getTemplateId());
    }

    /**
     * 保存模板草稿
     */
    @Transactional(rollbackFor = Exception.class)
    public DocDtos.TemplateDetail update(Long templateId, DocDtos.TemplateSave dto) {
        validateSave(dto);
        DocTemplate template = requireTemplate(templateId);

        DocTemplate sameCode = templateMapper.selectOne(new LambdaQueryWrapper<DocTemplate>()
                .eq(DocTemplate::getCode, dto.getCode())
                .ne(DocTemplate::getTemplateId, templateId)
                .last("LIMIT 1"));
        if (sameCode != null) {
            throw new IllegalArgumentException("模板编码已存在：" + dto.getCode());
        }

        template.setCode(dto.getCode());
        template.setName(dto.getName());
        template.setCategory(dto.getCategory());
        template.setRemark(dto.getRemark());
        template.setSourceFileId(dto.getSourceFileId());
        templateMapper.updateById(template);

        DocTemplateVersion version = latestVersion(templateId);
        if (version == null || "PUBLISHED".equals(version.getStatus())) {
            version = new DocTemplateVersion();
            version.setTemplateId(templateId);
            version.setVersionNo(nextVersionNo(templateId));
            version.setSourceFileId(dto.getSourceFileId());
            version.setStatus("DRAFT");
            version.setIsDeleted(0);
            version.setVersion(0);
            version.setHtml(dto.getHtml());
            version.setConfigJson(dto.getConfigJson());
            version.setPageJson(dto.getPageJson());
            versionMapper.insert(version);
        } else {
            version.setSourceFileId(dto.getSourceFileId());
            version.setHtml(dto.getHtml());
            version.setConfigJson(dto.getConfigJson());
            version.setPageJson(dto.getPageJson());
            versionMapper.updateById(version);
        }
        return detail(templateId);
    }

    /**
     * 发布模板
     */
    @Transactional(rollbackFor = Exception.class)
    public DocDtos.TemplateDetail publish(Long templateId) {
        DocTemplate template = requireTemplate(templateId);
        DocTemplateVersion version = latestVersion(templateId);
        if (version == null) {
            throw new IllegalArgumentException("模板没有可发布的版本");
        }
        DocDtos.Config config = parseConfig(version.getConfigJson());
        if (config.getSlots() == null || config.getSlots().isEmpty()) {
            throw new IllegalArgumentException("请至少配置一个签名位");
        }

        version.setStatus("PUBLISHED");
        version.setPublishedBy(EntityUtils.getCurrentUserId());
        version.setPublishedTime(LocalDateTime.now());
        versionMapper.updateById(version);

        template.setStatus("PUBLISHED");
        template.setCurrentVersionId(version.getVersionId());
        templateMapper.updateById(template);
        return detail(templateId);
    }

    /**
     * 停用模板
     */
    public void disable(Long templateId) {
        DocTemplate template = requireTemplate(templateId);
        template.setStatus("DISABLED");
        templateMapper.updateById(template);
    }

    // endregion

    // region 工具方法
    // ===================================
    // 工具方法
    // ===================================

    private DocTemplate requireTemplate(Long templateId) {
        DocTemplate template = templateId == null ? null : templateMapper.selectById(templateId);
        if (template == null) {
            throw new IllegalArgumentException("模板不存在：" + templateId);
        }
        return template;
    }

    private DocTemplateVersion latestVersion(Long templateId) {
        return versionMapper.selectOne(new LambdaQueryWrapper<DocTemplateVersion>()
                .eq(DocTemplateVersion::getTemplateId, templateId)
                .orderByDesc(DocTemplateVersion::getVersionNo)
                .last("LIMIT 1"));
    }

    private int nextVersionNo(Long templateId) {
        DocTemplateVersion latest = latestVersion(templateId);
        return latest == null ? 1 : latest.getVersionNo() + 1;
    }

    private void validateSave(DocDtos.TemplateSave dto) {
        if (dto == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        if (!StringUtils.hasText(dto.getCode())) {
            throw new IllegalArgumentException("模板编码不能为空");
        }
        if (!StringUtils.hasText(dto.getName())) {
            throw new IllegalArgumentException("模板名称不能为空");
        }
        if (!StringUtils.hasText(dto.getHtml())) {
            throw new IllegalArgumentException("模板内容不能为空，请先解析 docx");
        }
        parseConfig(dto.getConfigJson());
    }

    private DocDtos.Config parseConfig(String configJson) {
        if (!StringUtils.hasText(configJson)) {
            throw new IllegalArgumentException("模板配置不能为空");
        }
        try {
            DocDtos.Config config = objectMapper.readValue(configJson, DocDtos.Config.class);
            if (config == null) {
                throw new IllegalArgumentException("模板配置格式错误");
            }
            return config;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("模板配置 JSON 解析失败：" + ex.getMessage());
        }
    }
    // endregion
}
