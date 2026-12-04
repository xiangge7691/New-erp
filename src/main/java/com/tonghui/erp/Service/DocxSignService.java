package com.tonghui.erp.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tonghui.erp.Common.Dto.Doc.DocFileSignDtos.SignSlotDto;
import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Common.utils.PasswordHasher;
import com.tonghui.erp.Data.Entity.DocFileSignSlot;
import com.tonghui.erp.Data.Entity.EsignProfile;
import com.tonghui.erp.Data.Entity.EsignRecord;
import com.tonghui.erp.Data.Entity.FileInfo;
import com.tonghui.erp.Data.Entity.PersonnelFile;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.mapper.DocFileSignSlotMapper;
import com.tonghui.erp.Data.mapper.EsignRecordMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * docx 文件签署服务
 * <p>
 * 负责在 docx 书签（签名位）处插入签名图片、按绑定锁定内容控件锁定区，
 * 以及撤销签署时撤图、解锁、将签名记录标记为已撤销。
 * </p>
 */
@Service
public class DocxSignService {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /**
     * 业务类型：docx 文件
     */
    private static final String BIZ_TYPE = "DOC_FILE";

    /**
     * 签名状态：有效
     */
    private static final String STATUS_VALID = "VALID";

    /**
     * 签名状态：已撤销
     */
    private static final String STATUS_REVOKED = "REVOKED";

    /**
     * 锁定区绑定值：不锁定
     */
    private static final String LOCK_NONE = "NONE";

    /**
     * 锁定区绑定值：自动识别签名位所在内容控件
     */
    private static final String LOCK_AUTO = "AUTO";

    /**
     * 签名位书签名格式（Word 书签：字母开头，仅字母/数字/下划线）
     */
    private static final Pattern SLOT_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");

    // endregion

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    /**
     * 文件服务
     */
    @Autowired
    private FileInfoService fileInfoService;

    /**
     * 电子签名档案服务
     */
    @Autowired
    private EsignProfileService esignProfileService;

    /**
     * 电子签名记录 Mapper
     */
    @Autowired
    private EsignRecordMapper esignRecordMapper;

    /**
     * 用户 Mapper
     */
    @Autowired
    private UserMapper userMapper;

    /**
     * 签名位绑定 Mapper
     */
    @Autowired
    private DocFileSignSlotMapper signSlotMapper;

    // endregion

    // region 签署
    // ===================================
    // 签署
    // ===================================

    /**
     * 在 docx 指定签名位处插入签名图片，并按绑定锁定对应区域
     *
     * @param fileId   docx 文件ID
     * @param slot     签名位（书签名，可带或不带 {{}}）
     * @param password 登录密码
     * @param signerId 签署人人员档案ID（不传取当前登录人）
     * @return 签名流水号
     */
    @Transactional(rollbackFor = Exception.class)
    public String signFile(Long fileId, String slot, String password, Long signerId) throws Exception {
        String bookmark = normalizeSlot(slot);
        FileInfo info = fileInfoService.getById(fileId);
        if (info == null) {
            throw new IllegalArgumentException("文件不存在：" + fileId);
        }
        PersonnelFile signer = signerId == null
                ? esignProfileService.requireCurrentPersonnel()
                : esignProfileService.requirePersonnel(signerId);
        verifyPassword(password);
        EsignProfile profile = esignProfileService.getByPersonnel(signer.getPersonnelFileId());
        if (profile == null || profile.getSignImageFileId() == null) {
            throw new IllegalArgumentException("签署人尚未设置签名图片");
        }
        if (countValidSignature(fileId, bookmark) > 0) {
            throw new IllegalArgumentException("该签名位已签署，请先撤销后再签");
        }
        byte[] image = esignProfileService.readImage(profile);
        String contentType = esignProfileService.imageContentType(profile);

        String lockTag;
        Path path = Path.of(info.getFilePath());
        try (InputStream in = Files.newInputStream(path);
             XWPFDocument doc = new XWPFDocument(in)) {
            if (!DocxLockHelper.hasBookmark(doc, bookmark)) {
                throw new IllegalArgumentException("文档中未找到签名书签：" + bookmark);
            }
            insertSignatureImage(doc, bookmark, image, contentType,
                    profile.getImageWidth(), profile.getImageHeight());
            lockTag = resolveLockTag(doc, fileId, bookmark);
            if (lockTag != null && !DocxLockHelper.setLock(doc, lockTag, true)) {
                throw new IllegalArgumentException("绑定锁定区不存在：" + lockTag);
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                doc.write(out);
            }
        }

        EsignRecord record = new EsignRecord();
        record.setSignNo(nextSignNo());
        record.setBizType(BIZ_TYPE);
        record.setBizId(fileId);
        record.setSlotId(bookmark);
        record.setSignScope(lockTag == null ? "SELF" : "BLOCK");
        record.setBlockId(lockTag);
        record.setPersonnelFileId(signer.getPersonnelFileId());
        record.setUserId(EntityUtils.getCurrentUserId());
        record.setSignerName(signer.getName());
        record.setEmployeeNo(signer.getEmployeeNo());
        record.setMeaning(meaningOf(fileId, bookmark));
        record.setProviderCode("LOCAL");
        record.setSignStatus(STATUS_VALID);
        record.setSignImageFileId(profile.getSignImageFileId());
        record.setSignedTime(LocalDateTime.now());
        record.setIsDeleted(0);
        record.setVersion(0);
        esignRecordMapper.insert(record);
        return record.getSignNo();
    }

    /**
     * 在书签位置插入签名图片
     * <p>
     * 图片 run 先创建在临时段落中，再移动到书签结束标记之前，
     * 保证图片落在签名位书签范围内（后续撤图可精确定位）。
     * 图片宽度按所在表格单元格宽度自适应，避免撑出签名格压住相邻签名位。
     * </p>
     *
     * @param doc          文档
     * @param bookmark     书签名
     * @param image        签名图片字节
     * @param contentType  图片类型
     * @param imageWidth   签名图原始宽（像素，可为空）
     * @param imageHeight  签名图原始高（像素，可为空）
     */
    private void insertSignatureImage(XWPFDocument doc, String bookmark,
                                      byte[] image, String contentType,
                                      Integer imageWidth, Integer imageHeight) throws Exception {
        double widthPt = computeSignatureWidthPt(doc, bookmark);
        double ratio = imageWidth != null && imageWidth > 0 && imageHeight != null && imageHeight > 0
                ? (double) imageHeight / imageWidth
                : 0.30d;
        double heightPt = widthPt * ratio;

        XWPFParagraph holder = doc.createParagraph();
        XWPFRun run = holder.createRun();
        int type = contentType != null && contentType.toLowerCase().contains("jpeg")
                ? Document.PICTURE_TYPE_JPEG : Document.PICTURE_TYPE_PNG;
        try {
            run.addPicture(new ByteArrayInputStream(image), type, "signature.png",
                    Units.toEMU(widthPt), Units.toEMU(heightPt));
        } catch (Exception ex) {
            removeParagraph(doc, holder);
            throw new IllegalStateException("插入签名图片失败", ex);
        }
        XmlObject end = DocxLockHelper.findBookmarkEnd(doc, bookmark);
        if (end == null) {
            removeParagraph(doc, holder);
            throw new IllegalArgumentException("签名位书签结构不完整：" + bookmark);
        }
        try (XmlCursor from = run.getCTR().newCursor();
             XmlCursor to = end.newCursor()) {
            from.moveXml(to);
        }
        removeParagraph(doc, holder);
    }

    /**
     * 计算签名图片显示宽度
     * <p>
     * 默认 90 磅；签名位在表格单元格内时按单元格宽度收缩，
     * 预留左右边距，最小保留 30 磅保证可辨认。
     * </p>
     *
     * @param doc      文档
     * @param bookmark 书签名
     * @return 显示宽度（磅）
     */
    private double computeSignatureWidthPt(XWPFDocument doc, String bookmark) {
        double maxWidth = 90d;
        Double cellWidth = DocxLockHelper.findTableCellWidthPoints(doc, bookmark);
        if (cellWidth != null && cellWidth > 0) {
            maxWidth = Math.min(maxWidth, cellWidth - 6d);
        }
        return Math.max(30d, maxWidth);
    }

    /**
     * 删除临时段落
     *
     * @param doc       文档
     * @param paragraph 临时段落
     */
    private void removeParagraph(XWPFDocument doc, XWPFParagraph paragraph) {
        try {
            int pos = doc.getPosOfParagraph(paragraph);
            if (pos >= 0) {
                doc.removeBodyElement(pos);
            }
        } catch (Exception ignored) {
            // 临时段落清理失败不影响签署结果
        }
    }

    // endregion

    // region 撤销签署
    // ===================================
    // 撤销签署
    // ===================================

    /**
     * 撤销某个签名位的签署
     * <p>
     * 删除签名图片；若该锁定区已无其他有效签名则解锁；
     * 签名记录保留并标记为 REVOKED，用于审计追溯。
     * </p>
     *
     * @param fileId docx 文件ID
     * @param slot   签名位
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteSignature(Long fileId, String slot) throws Exception {
        String bookmark = normalizeSlot(slot);
        FileInfo info = fileInfoService.getById(fileId);
        if (info == null) {
            throw new IllegalArgumentException("文件不存在：" + fileId);
        }
        List<EsignRecord> records = esignRecordMapper.selectList(
                new LambdaQueryWrapper<EsignRecord>()
                        .eq(EsignRecord::getBizType, BIZ_TYPE)
                        .eq(EsignRecord::getBizId, fileId)
                        .eq(EsignRecord::getSlotId, bookmark)
                        .eq(EsignRecord::getSignStatus, STATUS_VALID));
        String lockTag = resolveRecordLockTag(records);
        boolean lockSettled = lockTag != null;

        Path path = Path.of(info.getFilePath());
        try (InputStream in = Files.newInputStream(path);
             XWPFDocument doc = new XWPFDocument(in)) {
            if (!lockSettled) {
                DocFileSignSlot binding = findBinding(fileId, bookmark);
                if (binding != null && StringUtils.hasText(binding.getLockTag())) {
                    String tag = binding.getLockTag().trim();
                    if (LOCK_NONE.equalsIgnoreCase(tag)) {
                        lockSettled = true;
                    } else if (!LOCK_AUTO.equalsIgnoreCase(tag)) {
                        lockTag = tag;
                        lockSettled = true;
                    }
                }
            }
            if (!lockSettled) {
                lockTag = DocxLockHelper.findEnclosingTag(doc, bookmark);
            }
            DocxLockHelper.removeSignatureImage(doc, bookmark);
            if (lockTag != null && !hasOtherSignatureOnLock(fileId, bookmark, lockTag)) {
                DocxLockHelper.setLock(doc, lockTag, false);
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                doc.write(out);
            }
        }

        for (EsignRecord record : records) {
            record.setSignStatus(STATUS_REVOKED);
            esignRecordMapper.updateById(record);
        }
    }

    /**
     * 判断同一锁定区是否还有其他签名位的有效签名
     *
     * @param fileId  文件ID
     * @param slot    当前签名位
     * @param lockTag 锁定区tag
     * @return 是否还有其他有效签名
     */
    private boolean hasOtherSignatureOnLock(Long fileId, String slot, String lockTag) {
        Long count = esignRecordMapper.selectCount(
                new LambdaQueryWrapper<EsignRecord>()
                        .eq(EsignRecord::getBizType, BIZ_TYPE)
                        .eq(EsignRecord::getBizId, fileId)
                        .eq(EsignRecord::getBlockId, lockTag)
                        .eq(EsignRecord::getSignStatus, STATUS_VALID)
                        .ne(EsignRecord::getSlotId, slot));
        return count != null && count > 0;
    }

    // endregion

    // region 签名位配置
    // ===================================
    // 签名位配置
    // ===================================

    /**
     * 查询文件的签名位配置及签署状态
     *
     * @param fileId docx 文件ID
     * @return 签名位列表（含绑定与已签状态）
     */
    public List<SignSlotDto> listSlots(Long fileId) {
        List<DocFileSignSlot> bindings = signSlotMapper.selectList(
                new LambdaQueryWrapper<DocFileSignSlot>()
                        .eq(DocFileSignSlot::getFileId, fileId)
                        .orderByAsc(DocFileSignSlot::getSortNo));
        List<EsignRecord> records = listValidRecords(fileId);
        Map<String, EsignRecord> recordMap = new LinkedHashMap<>();
        for (EsignRecord record : records) {
            recordMap.put(record.getSlotId(), record);
        }

        List<SignSlotDto> result = new ArrayList<>();
        for (DocFileSignSlot binding : bindings) {
            result.add(toDto(binding, recordMap.remove(binding.getSlotName())));
        }
        // 兼容绑定表尚未建立、但文档里已有签署记录的情况
        for (EsignRecord record : recordMap.values()) {
            SignSlotDto dto = new SignSlotDto();
            dto.setSlotName(record.getSlotId());
            dto.setMeaning(record.getMeaning());
            dto.setLockTag(record.getBlockId());
            applySigned(dto, record);
            result.add(dto);
        }
        return result;
    }

    /**
     * 保存签名位与锁定区绑定（整体覆盖）
     *
     * @param fileId docx 文件ID
     * @param slots  签名位列表
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveSlots(Long fileId, List<SignSlotDto> slots) {
        FileInfo info = fileInfoService.getById(fileId);
        if (info == null) {
            throw new IllegalArgumentException("文件不存在：" + fileId);
        }
        if (slots == null) {
            slots = new ArrayList<>();
        }
        List<String> names = new ArrayList<>();
        for (SignSlotDto dto : slots) {
            String name = normalizeSlot(dto.getSlotName());
            if (names.contains(name)) {
                throw new IllegalArgumentException("签名位重复：" + name);
            }
            names.add(name);
        }
        signSlotMapper.deleteByFileId(fileId);
        int sort = 0;
        for (SignSlotDto dto : slots) {
            DocFileSignSlot entity = new DocFileSignSlot();
            entity.setFileId(fileId);
            entity.setSlotName(normalizeSlot(dto.getSlotName()));
            entity.setRoleCode(dto.getRoleCode());
            entity.setMeaning(dto.getMeaning());
            entity.setLockTag(StringUtils.hasText(dto.getLockTag()) ? dto.getLockTag().trim() : null);
            entity.setSortNo(dto.getSortNo() == null ? sort : dto.getSortNo());
            entity.setIsDeleted(0);
            entity.setVersion(0);
            signSlotMapper.insert(entity);
            sort++;
        }
    }

    /**
     * 转换签名位绑定为 DTO
     *
     * @param binding 绑定实体
     * @param record  已签记录（可为 null）
     * @return DTO
     */
    private SignSlotDto toDto(DocFileSignSlot binding, EsignRecord record) {
        SignSlotDto dto = new SignSlotDto();
        dto.setSlotName(binding.getSlotName());
        dto.setRoleCode(binding.getRoleCode());
        dto.setMeaning(binding.getMeaning());
        dto.setLockTag(binding.getLockTag());
        dto.setSortNo(binding.getSortNo());
        dto.setSigned(record != null);
        if (record != null) {
            applySigned(dto, record);
        }
        return dto;
    }

    /**
     * 填充已签信息
     *
     * @param dto    签名位 DTO
     * @param record 签署记录
     */
    private void applySigned(SignSlotDto dto, EsignRecord record) {
        dto.setSigned(true);
        dto.setSignerName(record.getSignerName());
        dto.setSignedTime(record.getSignedTime());
        dto.setSignNo(record.getSignNo());
    }

    // endregion

    // region 内部工具方法
    // ===================================
    // 内部工具方法
    // ===================================

    /**
     * 规范化并校验签名位书签名
     *
     * @param slot 原始签名位
     * @return 规范化书签名
     */
    private String normalizeSlot(String slot) {
        String value = slot == null ? "" : slot.replace("{{", "").replace("}}", "").trim();
        if (!SLOT_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("签名位不合法：" + slot);
        }
        return value;
    }

    /**
     * 统计签名位当前有效签名数量
     *
     * @param fileId   文件ID
     * @param bookmark 书签名
     * @return 有效签名数量
     */
    private long countValidSignature(Long fileId, String bookmark) {
        Long count = esignRecordMapper.selectCount(
                new LambdaQueryWrapper<EsignRecord>()
                        .eq(EsignRecord::getBizType, BIZ_TYPE)
                        .eq(EsignRecord::getBizId, fileId)
                        .eq(EsignRecord::getSlotId, bookmark)
                        .eq(EsignRecord::getSignStatus, STATUS_VALID));
        return count == null ? 0 : count;
    }

    /**
     * 查询文件全部有效签署记录
     *
     * @param fileId 文件ID
     * @return 签署记录
     */
    private List<EsignRecord> listValidRecords(Long fileId) {
        return esignRecordMapper.selectList(
                new LambdaQueryWrapper<EsignRecord>()
                        .eq(EsignRecord::getBizType, BIZ_TYPE)
                        .eq(EsignRecord::getBizId, fileId)
                        .eq(EsignRecord::getSignStatus, STATUS_VALID)
                        .orderByAsc(EsignRecord::getSignedTime));
    }

    /**
     * 解析签署记录对应的锁定区tag
     *
     * @param records 签署记录
     * @return 锁定区tag；无则返回 null
     */
    private String resolveRecordLockTag(List<EsignRecord> records) {
        for (EsignRecord record : records) {
            if (StringUtils.hasText(record.getBlockId())) {
                return record.getBlockId();
            }
        }
        return null;
    }

    /**
     * 解析签名位绑定的锁定区 tag
     *
     * @param doc      文档
     * @param fileId   文件ID
     * @param bookmark 书签名
     * @return 锁定区tag；不锁定时返回 null
     */
    private String resolveLockTag(XWPFDocument doc, Long fileId, String bookmark) {
        DocFileSignSlot binding = findBinding(fileId, bookmark);
        if (binding != null && StringUtils.hasText(binding.getLockTag())) {
            String tag = binding.getLockTag().trim();
            if (LOCK_NONE.equalsIgnoreCase(tag)) {
                return null;
            }
            if (!LOCK_AUTO.equalsIgnoreCase(tag)) {
                return tag;
            }
        }
        return DocxLockHelper.findEnclosingTag(doc, bookmark);
    }

    /**
     * 查询签名位绑定
     *
     * @param fileId   文件ID
     * @param bookmark 书签名
     * @return 绑定；不存在时返回 null
     */
    private DocFileSignSlot findBinding(Long fileId, String bookmark) {
        return signSlotMapper.selectOne(
                new LambdaQueryWrapper<DocFileSignSlot>()
                        .eq(DocFileSignSlot::getFileId, fileId)
                        .eq(DocFileSignSlot::getSlotName, bookmark)
                        .last("LIMIT 1"));
    }

    /**
     * 取签名位展示名称
     *
     * @param fileId   文件ID
     * @param bookmark 书签名
     * @return 展示名称
     */
    private String meaningOf(Long fileId, String bookmark) {
        DocFileSignSlot binding = findBinding(fileId, bookmark);
        if (binding != null && StringUtils.hasText(binding.getMeaning())) {
            return binding.getMeaning();
        }
        return bookmark.startsWith("SIGN_R2_") ? "复核人" : "检查人";
    }

    /**
     * 校验登录密码
     *
     * @param password 登录密码
     */
    private void verifyPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("请输入登录密码");
        }
        User user = userMapper.selectById(EntityUtils.getCurrentUserId());
        if (user == null || !PasswordHasher.verifyPassword(password, user.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
    }

    /**
     * 生成签名流水号
     *
     * @return 签名流水号
     */
    private String nextSignNo() {
        String prefix = "ES-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        Long count = esignRecordMapper.selectCount(
                new LambdaQueryWrapper<EsignRecord>()
                        .likeRight(EsignRecord::getSignNo, prefix));
        return prefix + String.format("%04d", (count == null ? 0 : count) + 1);
    }

    // endregion
}
