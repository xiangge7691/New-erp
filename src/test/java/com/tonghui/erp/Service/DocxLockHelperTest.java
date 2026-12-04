package com.tonghui.erp.Service;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * docx 内容控件锁定与签名图片删除工具测试
 */
class DocxLockHelperTest {

    /**
     * WordprocessingML 主命名空间
     */
    private static final String W_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    /**
     * 验证：签名位所在内容控件可识别、可加锁/解锁，签名图片可按书签范围删除
     */
    @Test
    void shouldLockEnclosingRegionAndRemoveSignatureImage() throws Exception {
        byte[] bytes = buildDocx();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            // 签名位位于 LOCK_1 内容控件内，应能识别出所属锁定区
            assertEquals("LOCK_1", DocxLockHelper.findEnclosingTag(doc, "SIGN_R1_TEST"));
            assertTrue(DocxLockHelper.hasBookmark(doc, "SIGN_R1_TEST"));

            // 加锁
            assertTrue(DocxLockHelper.setLock(doc, "LOCK_1", true));
            assertTrue(doc.getDocument().xmlText().contains("sdtContentLocked"));

            // 模拟签署插入的图片 run
            insertDrawingRun(doc);
            assertTrue(doc.getDocument().xmlText().contains("w:drawing"));

            // 撤图只删除图片，保留签名位书签
            assertTrue(DocxLockHelper.removeSignatureImage(doc, "SIGN_R1_TEST"));
            assertFalse(doc.getDocument().xmlText().contains("w:drawing"));
            assertTrue(DocxLockHelper.hasBookmark(doc, "SIGN_R1_TEST"));

            // 解锁
            assertTrue(DocxLockHelper.setLock(doc, "LOCK_1", false));
            assertTrue(doc.getDocument().xmlText().contains("w:lock")
                    && doc.getDocument().xmlText().contains("unlocked"));
        }
    }

    /**
     * 构造含锁定区内容控件和签名位书签的 docx
     */
    private byte[] buildDocx() throws Exception {
        try (XWPFDocument doc = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("示例正文");

            String xml = "<w:sdt xmlns:w='" + W_NS + "'>"
                    + "<w:sdtPr><w:tag w:val='LOCK_1'/></w:sdtPr>"
                    + "<w:sdtContent><w:p>"
                    + "<w:r><w:t>签名区</w:t></w:r>"
                    + "<w:bookmarkStart w:id='8' w:name='SIGN_R1_TEST'/>"
                    + "<w:bookmarkEnd w:id='8'/>"
                    + "</w:p></w:sdtContent>"
                    + "</w:sdt>";
            XmlObject sdt = XmlObject.Factory.parse(xml);
            XmlObject body = doc.getDocument().getBody();
            try (XmlCursor bodyCursor = body.newCursor();
                 XmlCursor sdtCursor = sdt.newCursor()) {
                // parse 结果是文档节点，先进入根元素再移动
                sdtCursor.toFirstChild();
                bodyCursor.toEndToken();
                sdtCursor.moveXml(bodyCursor);
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    /**
     * 在签名位书签结束标记前插入一个图片 run（模拟签署）
     */
    private void insertDrawingRun(XWPFDocument doc) throws Exception {
        XmlObject end = DocxLockHelper.findBookmarkEnd(doc, "SIGN_R1_TEST");
        assertNotNull(end);
        XmlObject run = XmlObject.Factory.parse(
                "<w:r xmlns:w='" + W_NS + "'><w:drawing/></w:r>");
        try (XmlCursor from = run.newCursor();
             XmlCursor to = end.newCursor()) {
            from.toFirstChild();
            from.moveXml(to);
        }
    }
}
