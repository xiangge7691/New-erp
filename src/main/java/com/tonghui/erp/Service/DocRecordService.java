package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Common.utils.PasswordHasher;
import com.tonghui.erp.Data.Entity.DocRecord;
import com.tonghui.erp.Data.Entity.DocRecordLock;
import com.tonghui.erp.Data.Entity.DocTemplate;
import com.tonghui.erp.Data.Entity.DocTemplateVersion;
import com.tonghui.erp.Data.Entity.EsignProfile;
import com.tonghui.erp.Data.Entity.EsignRecord;
import com.tonghui.erp.Data.Entity.PersonnelFile;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.mapper.DocRecordLockMapper;
import com.tonghui.erp.Data.mapper.DocRecordMapper;
import com.tonghui.erp.Data.mapper.DocTemplateMapper;
import com.tonghui.erp.Data.mapper.DocTemplateVersionMapper;
import com.tonghui.erp.Data.mapper.EsignRecordMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Word 记录实例服务
 * <p>
 * 负责记录创建、HTML 保存（锁定校验）、签署（服务端插入签名、写锁定快照）、
 * 验签与签名列表。
 * </p>
 */
@Service
public class DocRecordService {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private DocRecordMapper recordMapper;

    @Autowired
    private DocRecordLockMapper lockMapper;

    @Autowired
    private DocTemplateMapper templateMapper;

    @Autowired
    private DocTemplateVersionMapper versionMapper;

    @Autowired
    private EsignRecordMapper esignRecordMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private com.tonghui.erp.Data.mapper.PersonnelFileMapper personnelFileMapper;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DocHtmlGuard htmlGuard;

    @Autowired
    private EsignProfileService esignProfileService;

    /** 验证版开关：允许指定签署人 */
    @Value("${esign.demo-mode:false}")
    private boolean demoMode;

    // endregion

    // region 创建与查询
    // ===================================
    // 创建与查询
    // ===================================

    /**
     * 按模板发布版本创建记录
     */
    @Transactional(rollbackFor = Exception.class)
    public DocRecord create(DocDtos.RecordCreate dto) {
        if (dto == null || dto.getTemplateId() == null) {
            throw new IllegalArgumentException("模板ID不能为空");
        }
        DocTemplate template = templateMapper.selectById(dto.getTemplateId());
        if (template == null) {
            throw new IllegalArgumentException("模板不存在");
        }
        if (!"PUBLISHED".equals(template.getStatus()) || template.getCurrentVersionId() == null) {
            throw new IllegalArgumentException("模板尚未发布，不能创建记录");
        }
        DocTemplateVersion version = versionMapper.selectById(template.getCurrentVersionId());
        if (version == null) {
            throw new IllegalArgumentException("模板当前版本不存在");
        }

        DocRecord record = new DocRecord();
        record.setRecordNo(nextRecordNo());
        record.setTemplateId(template.getTemplateId());
        record.setTemplateVersionId(version.getVersionId());
        record.setTitle(StringUtils.hasText(dto.getTitle()) ? dto.getTitle() : template.getName());
        record.setBizType(dto.getBizType());
        record.setBizId(dto.getBizId());
        record.setStatus("DRAFT");
        record.setHtml(htmlGuard.normalize(version.getHtml()));
        record.setPageJson(version.getPageJson());
        record.setContentHash(htmlGuard.sha256(record.getHtml()));
        record.setSignedCount(0);
        record.setIsDeleted(0);
        record.setVersion(0);
        recordMapper.insert(record);
        return record;
    }

    /**
     * 分页查询记录
     */
    public PagedResult<DocRecord> page(PageRequestDto request, String keyword, String status) {
        Page<DocRecord> page = PagedResult.toMybatisPage(request);
        LambdaQueryWrapper<DocRecord> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(DocRecord::getRecordNo, keyword)
                    .or().like(DocRecord::getTitle, keyword));
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(DocRecord::getStatus, status);
        }
        wrapper.orderByDesc(DocRecord::getRecordId);
        return PagedResult.fromPage(recordMapper.selectPage(page, wrapper), request);
    }

    /**
     * 记录详情
     */
    public DocDtos.RecordDetail detail(Long recordId) {
        DocRecord record = requireRecord(recordId);
        DocTemplateVersion version = versionMapper.selectById(record.getTemplateVersionId());
        DocDtos.RecordDetail detail = new DocDtos.RecordDetail();
        detail.setRecord(record);
        detail.setConfig(parseConfig(version == null ? null : version.getConfigJson()));
        detail.setPage(parsePage(record.getPageJson()));
        detail.setSignatures(listSignatures(recordId));
        return detail;
    }

    /**
     * 签名列表
     */
    public List<EsignRecord> listSignatures(Long recordId) {
        return esignRecordMapper.selectList(new LambdaQueryWrapper<EsignRecord>()
                .eq(EsignRecord::getBizType, "DOC_RECORD")
                .eq(EsignRecord::getBizId, recordId)
                .eq(EsignRecord::getSignStatus, "VALID")
                .orderByAsc(EsignRecord::getRecordId));
    }
    // endregion

    // region 保存 HTML
    // ===================================
    // 保存 HTML
    // ===================================

    /**
     * 保存记录 HTML（锁定元素不可修改）
     */
    public DocRecord saveHtml(Long recordId, String html) {
        DocRecord record = requireRecord(recordId);
        if ("LOCKED".equals(record.getStatus())) {
            throw new IllegalArgumentException("记录已锁定，不能修改");
        }
        if (!StringUtils.hasText(html)) {
            throw new IllegalArgumentException("内容不能为空");
        }
        for (DocRecordLock lock : listLocks(recordId)) {
            htmlGuard.assertUnchanged(html, parseHashes(lock.getElementHashes()));
        }
        String normalized = htmlGuard.normalize(html);
        record.setHtml(normalized);
        record.setContentHash(htmlGuard.sha256(normalized));
        recordMapper.updateById(record);
        return record;
    }
    // endregion

    // region 签署
    // ===================================
    // 签署
    // ===================================

    /**
     * 签署签名位
     */
    @Transactional(rollbackFor = Exception.class)
    public DocDtos.SignResult sign(Long recordId, DocDtos.SignRequest request) {
        if (request == null || !StringUtils.hasText(request.getSlotId())) {
            throw new IllegalArgumentException("签名位不能为空");
        }
        DocRecord record = requireRecord(recordId);
        if ("LOCKED".equals(record.getStatus())) {
            throw new IllegalArgumentException("记录已锁定，不能继续签署");
        }
        DocTemplateVersion version = versionMapper.selectById(record.getTemplateVersionId());
        DocDtos.Config config = parseConfig(version == null ? null : version.getConfigJson());
        DocDtos.Slot slot = findSlot(config, request.getSlotId());
        if (slot == null) {
            throw new IllegalArgumentException("签名位不存在：" + request.getSlotId());
        }
        Long signed = esignRecordMapper.selectCount(new LambdaQueryWrapper<EsignRecord>()
                .eq(EsignRecord::getBizType, "DOC_RECORD")
                .eq(EsignRecord::getBizId, recordId)
                .eq(EsignRecord::getSlotId, slot.getId()));
        if (signed != null && signed > 0) {
            throw new IllegalArgumentException("该签名位已签署");
        }

        // 签署人：正式版取当前登录人；验证版可指定
        PersonnelFile personnel = resolveSigner(request.getSignerPersonnelId());
        verifyPassword(request.getPassword());

        EsignProfile profile = esignProfileService.getByPersonnel(personnel.getPersonnelFileId());
        if (profile == null || profile.getSignImageFileId() == null) {
            throw new IllegalArgumentException("签署人尚未设置签名图片");
        }
        if (profile.getStatus() != null && profile.getStatus() != 1) {
            throw new IllegalArgumentException("签署人签名已停用");
        }

        String signNo = nextSignNo();
        String signTime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        byte[] imageBytes;
        try {
            imageBytes = esignProfileService.readImage(profile);
        } catch (Exception ex) {
            throw new IllegalArgumentException("读取签名图片失败");
        }
        String imageType = esignProfileService.imageContentType(profile);
        String dataUrl = "data:" + imageType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
        String roleName = roleName(config, slot.getRole());
        String block = "<span class=\"esign-block\" data-sign-no=\"" + signNo + "\" contenteditable=\"false\">"
                + "<img src=\"" + dataUrl + "\" alt=\"签名\"/>"
                + "<span class=\"meta\">" + escape(roleName) + " · " + escape(personnel.getName())
                + " · " + signTime + "</span></span>";

        String newHtml = htmlGuard.insertBlock(record.getHtml(), slot.getElId(), block);
        newHtml = htmlGuard.normalize(newHtml);

        // 锁定范围
        String lockKey = StringUtils.hasText(slot.getLockId()) ? slot.getLockId() : "AUTO";
        List<String> targets = resolveLockTargets(newHtml, slot, config);
        Map<String, String> hashes = htmlGuard.snapshot(newHtml, targets);
        saveLock(recordId, lockKey, hashes);

        EsignRecord esign = new EsignRecord();
        esign.setSignNo(signNo);
        esign.setBizType("DOC_RECORD");
        esign.setBizId(recordId);
        esign.setSlotId(slot.getId());
        esign.setSignScope("DOC".equals(lockKey) ? "DOC" : "BLOCK");
        esign.setBlockId(lockKey);
        esign.setPersonnelFileId(personnel.getPersonnelFileId());
        esign.setUserId(EntityUtils.getCurrentUserId());
        esign.setSignerName(personnel.getName());
        esign.setEmployeeNo(personnel.getEmployeeNo());
        esign.setMeaning(StringUtils.hasText(slot.getMeaning()) ? slot.getMeaning() : roleName);
        esign.setProviderCode("LOCAL");
        esign.setSignStatus("VALID");
        esign.setSignImageFileId(profile.getSignImageFileId());
        esign.setContentHash(htmlGuard.sha256(newHtml));
        esign.setSignedTime(LocalDateTime.now());
        esign.setIsDeleted(0);
        esign.setVersion(0);
        esignRecordMapper.insert(esign);

        record.setHtml(newHtml);
        record.setContentHash(esign.getContentHash());
        record.setSignedCount((int) (signedCount(recordId)));
        record.setStatus(record.getSignedCount() >= safeSize(config.getSlots()) ? "LOCKED" : "SIGNING");
        recordMapper.updateById(record);

        DocDtos.SignResult result = new DocDtos.SignResult();
        result.setSignNo(signNo);
        result.setStatus(record.getStatus());
        result.setHtml(newHtml);
        result.setLocked(List.of(lockKey));
        return result;
    }

    /**
     * 手动整篇锁定（管理员）
     */
    public void lock(Long recordId) {
        DocRecord record = requireRecord(recordId);
        record.setStatus("LOCKED");
        recordMapper.updateById(record);
    }

    /**
     * 验签：逐元素比对锁定哈希
     */
    public DocDtos.VerifyResult verify(Long recordId) {
        DocRecord record = requireRecord(recordId);
        List<String> errors = new ArrayList<>();
        for (DocRecordLock lock : listLocks(recordId)) {
            try {
                htmlGuard.assertUnchanged(record.getHtml(), parseHashes(lock.getElementHashes()));
            } catch (IllegalArgumentException ex) {
                errors.add(ex.getMessage());
            }
        }
        if (listSignatures(recordId).isEmpty()) {
            errors.add("记录尚无签名");
        }
        DocDtos.VerifyResult result = new DocDtos.VerifyResult();
        result.setValid(errors.isEmpty());
        result.setErrors(errors);
        return result;
    }

    /**
     * 读取签名图（按签名流水号）
     */
    public byte[] readSignImage(String signNo) throws Exception {
        EsignRecord esign = esignRecordMapper.selectOne(new LambdaQueryWrapper<EsignRecord>()
                .eq(EsignRecord::getSignNo, signNo));
        if (esign == null || esign.getSignImageFileId() == null) {
            throw new IllegalArgumentException("签名图片不存在");
        }
        EsignProfile profile = new EsignProfile();
        profile.setSignImageFileId(esign.getSignImageFileId());
        return esignProfileService.readImage(profile);
    }

    /**
     * 签名图内容类型
     */
    public String signImageContentType(String signNo) {
        EsignRecord esign = esignRecordMapper.selectOne(new LambdaQueryWrapper<EsignRecord>()
                .eq(EsignRecord::getSignNo, signNo));
        if (esign == null) {
            return "image/png";
        }
        EsignProfile profile = new EsignProfile();
        profile.setSignImageFileId(esign.getSignImageFileId());
        return esignProfileService.imageContentType(profile);
    }
    // endregion

    // region 内部方法
    // ===================================
    // 内部方法
    // ===================================

    private DocRecord requireRecord(Long recordId) {
        DocRecord record = recordId == null ? null : recordMapper.selectById(recordId);
        if (record == null) {
            throw new IllegalArgumentException("记录不存在：" + recordId);
        }
        return record;
    }

    private List<DocRecordLock> listLocks(Long recordId) {
        return lockMapper.selectList(new LambdaQueryWrapper<DocRecordLock>()
                .eq(DocRecordLock::getRecordId, recordId));
    }

    private void saveLock(Long recordId, String lockKey, Map<String, String> hashes) {
        DocRecordLock old = lockMapper.selectOne(new LambdaQueryWrapper<DocRecordLock>()
                .eq(DocRecordLock::getRecordId, recordId)
                .eq(DocRecordLock::getLockKey, lockKey));
        String json;
        try {
            json = objectMapper.writeValueAsString(hashes);
        } catch (Exception ex) {
            throw new IllegalArgumentException("锁定快照序列化失败");
        }
        if (old == null) {
            DocRecordLock lock = new DocRecordLock();
            lock.setRecordId(recordId);
            lock.setLockKey(lockKey);
            lock.setElementHashes(json);
            lock.setLockedTime(LocalDateTime.now());
            lockMapper.insert(lock);
        } else {
            old.setElementHashes(json);
            old.setLockedTime(LocalDateTime.now());
            lockMapper.updateById(old);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parseHashes(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            throw new IllegalArgumentException("锁定快照解析失败");
        }
    }

    private List<String> resolveLockTargets(String html, DocDtos.Slot slot, DocDtos.Config config) {
        String lockKey = StringUtils.hasText(slot.getLockId()) ? slot.getLockId() : "AUTO";
        if ("DOC".equals(lockKey)) {
            return htmlGuard.allElementIds(html);
        }
        if ("AUTO".equals(lockKey)) {
            return htmlGuard.tableElementIds(html, slot.getElId());
        }
        if ("SELF".equals(lockKey)) {
            return List.of(slot.getElId());
        }
        if (config.getLocks() != null) {
            for (DocDtos.Lock lock : config.getLocks()) {
                if (lockKey.equals(lock.getId()) && lock.getElements() != null) {
                    return lock.getElements();
                }
            }
        }
        return List.of(slot.getElId());
    }

    private PersonnelFile resolveSigner(Long signerPersonnelId) {
        if (demoMode && signerPersonnelId != null) {
            PersonnelFile personnel = personnelFileMapper.selectById(signerPersonnelId);
            if (personnel == null) {
                throw new IllegalArgumentException("签署人人员档案不存在");
            }
            if (personnel.getStatus() != null && personnel.getStatus() != 1) {
                throw new IllegalArgumentException("签署人已离职");
            }
            return personnel;
        }
        return esignProfileService.requireCurrentPersonnel();
    }

    private void verifyPassword(String password) {
        if (!StringUtils.hasText(password)) {
            throw new IllegalArgumentException("请输入登录密码");
        }
        User user = userMapper.selectById(EntityUtils.getCurrentUserId());
        if (user == null || !PasswordHasher.verifyPassword(password, user.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
    }

    private DocDtos.Config parseConfig(String json) {
        try {
            DocDtos.Config config = objectMapper.readValue(json == null ? "{}" : json, DocDtos.Config.class);
            return config == null ? new DocDtos.Config() : config;
        } catch (Exception ex) {
            throw new IllegalArgumentException("模板配置解析失败");
        }
    }

    private DocDtos.Page parsePage(String json) {
        try {
            return json == null ? null : objectMapper.readValue(json, DocDtos.Page.class);
        } catch (Exception ex) {
            return null;
        }
    }

    private DocDtos.Slot findSlot(DocDtos.Config config, String slotId) {
        if (config.getSlots() == null) {
            return null;
        }
        for (DocDtos.Slot slot : config.getSlots()) {
            if (slotId.equals(slot.getId())) {
                return slot;
            }
        }
        return null;
    }

    private String roleName(DocDtos.Config config, String roleKey) {
        if (config.getRoles() != null) {
            for (DocDtos.Role role : config.getRoles()) {
                if (role.getKey().equals(roleKey)) {
                    return role.getName();
                }
            }
        }
        return roleKey;
    }

    private int safeSize(List<?> list) {
        return list == null ? 0 : list.size();
    }

    private long signedCount(Long recordId) {
        Long count = esignRecordMapper.selectCount(new LambdaQueryWrapper<EsignRecord>()
                .eq(EsignRecord::getBizType, "DOC_RECORD")
                .eq(EsignRecord::getBizId, recordId)
                .eq(EsignRecord::getSignStatus, "VALID"));
        return count == null ? 0 : count;
    }

    private String nextRecordNo() {
        String prefix = "DR-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        Long count = recordMapper.selectCount(new LambdaQueryWrapper<DocRecord>()
                .likeRight(DocRecord::getRecordNo, prefix));
        return prefix + String.format("%04d", (count == null ? 0 : count) + 1);
    }

    private String nextSignNo() {
        String prefix = "ES-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        Long count = esignRecordMapper.selectCount(new LambdaQueryWrapper<EsignRecord>()
                .likeRight(EsignRecord::getSignNo, prefix));
        return prefix + String.format("%04d", (count == null ? 0 : count) + 1);
    }

    private String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
    // endregion
}
