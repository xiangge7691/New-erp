package com.tonghui.erp.Service;

import com.tonghui.erp.Common.utils.EntityUtils;
import com.tonghui.erp.Common.utils.PasswordHasher;
import com.tonghui.erp.Data.Entity.EsignProfile;
import com.tonghui.erp.Data.Entity.EsignRecord;
import com.tonghui.erp.Data.Entity.FileInfo;
import com.tonghui.erp.Data.Entity.PersonnelFile;
import com.tonghui.erp.Data.Entity.User;
import com.tonghui.erp.Data.mapper.EsignRecordMapper;
import com.tonghui.erp.Data.mapper.UserMapper;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * docx 文件签署服务
 * <p>
 * 在 docx 中查找签名占位符（{{SIGN_R1_1}}），替换为签名图片，
 * 并写入签名事件。用于“运行签署页走 DocxEditor”的验证链路。
 * </p>
 */
@Service
public class DocxSignService {

    @Autowired
    private FileInfoService fileInfoService;

    @Autowired
    private EsignProfileService esignProfileService;

    @Autowired
    private EsignRecordMapper esignRecordMapper;

    @Autowired
    private UserMapper userMapper;

    /**
     * 在 docx 指定占位符处插入签名图片
     *
     * @param fileId    docx 文件ID
     * @param slot      签名位（如 SIGN_R1_1，可带或不带 {{}}）
     * @param password  登录密码
     * @param signerId  签署人人员档案ID（不传取当前登录人）
     * @return 签名流水号
     */
    @Transactional(rollbackFor = Exception.class)
    public String signFile(Long fileId, String slot, String password, Long signerId) throws Exception {
        if (slot == null || slot.isBlank()) {
            throw new IllegalArgumentException("签名位不能为空");
        }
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
        byte[] image = esignProfileService.readImage(profile);
        String contentType = esignProfileService.imageContentType(profile);
        String placeholder = slot.startsWith("{{") ? slot : "{{" + slot + "}}";

        Path path = Path.of(info.getFilePath());
        boolean replaced;
        try (InputStream in = Files.newInputStream(path);
             XWPFDocument doc = new XWPFDocument(in)) {
            replaced = replacePlaceholder(doc, placeholder, image, contentType);
            if (!replaced) {
                throw new IllegalArgumentException("文档中未找到签名占位符：" + placeholder);
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                doc.write(out);
            }
        }

        String signNo = nextSignNo();
        EsignRecord record = new EsignRecord();
        record.setSignNo(signNo);
        record.setBizType("DOC_FILE");
        record.setBizId(fileId);
        record.setSlotId(slot.replace("{{", "").replace("}}", ""));
        record.setSignScope("BLOCK");
        record.setPersonnelFileId(signer.getPersonnelFileId());
        record.setUserId(EntityUtils.getCurrentUserId());
        record.setSignerName(signer.getName());
        record.setEmployeeNo(signer.getEmployeeNo());
        record.setMeaning(slot);
        record.setProviderCode("LOCAL");
        record.setSignStatus("VALID");
        record.setSignImageFileId(profile.getSignImageFileId());
        record.setSignedTime(LocalDateTime.now());
        record.setIsDeleted(0);
        record.setVersion(0);
        esignRecordMapper.insert(record);
        return signNo;
    }

    private boolean replacePlaceholder(XWPFDocument doc, String placeholder, byte[] image, String contentType) {
        boolean done = false;
        for (XWPFParagraph p : allParagraphs(doc)) {
            if (!p.getText().contains(placeholder)) {
                continue;
            }
            for (XWPFRun run : p.getRuns()) {
                String text = run.text();
                if (text == null || !text.contains(placeholder)) {
                    continue;
                }
                run.setText(text.replace(placeholder, ""), 0);
                int type = contentType != null && contentType.toLowerCase().contains("jpeg")
                        ? Document.PICTURE_TYPE_JPEG : Document.PICTURE_TYPE_PNG;
                try {
                    run.addPicture(new ByteArrayInputStream(image), type, "signature.png",
                            Units.toEMU(90), Units.toEMU(36));
                    done = true;
                } catch (Exception ex) {
                    throw new IllegalStateException("插入签名图片失败", ex);
                }
                break;
            }
        }
        return done;
    }

    private List<XWPFParagraph> allParagraphs(XWPFDocument doc) {
        List<XWPFParagraph> list = new ArrayList<>(doc.getParagraphs());
        for (XWPFTable table : doc.getTables()) {
            for (XWPFTableRow row : table.getRows()) {
                for (XWPFTableCell cell : row.getTableCells()) {
                    list.addAll(cell.getParagraphs());
                }
            }
        }
        return list;
    }

    private void verifyPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("请输入登录密码");
        }
        User user = userMapper.selectById(EntityUtils.getCurrentUserId());
        if (user == null || !PasswordHasher.verifyPassword(password, user.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
    }

    private String nextSignNo() {
        String prefix = "ES-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        Long count = esignRecordMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<EsignRecord>()
                        .likeRight(EsignRecord::getSignNo, prefix));
        return prefix + String.format("%04d", (count == null ? 0 : count) + 1);
    }
}
