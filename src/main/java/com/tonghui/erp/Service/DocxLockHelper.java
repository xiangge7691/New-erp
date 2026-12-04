package com.tonghui.erp.Service;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLock;

import javax.xml.namespace.QName;

/**
 * docx 内容控件锁定工具
 * <p>
 * 负责在 docx 中按内容控件 tag（w:tag）查找锁定区、设置 w:lock，
 * 以及定位签名位书签、删除签名位范围内的签名图片。
 * 所有操作直接读写 OOXML 节点，供签署/撤销服务复用。
 * </p>
 */
public final class DocxLockHelper {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /**
     * WordprocessingML 主命名空间
     */
    private static final String W_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    /**
     * 内容控件 tag 的 XPath（从文档 body 向下查找）
     */
    private static final String TAG_XPATH =
            "declare namespace w='" + W_NS + "' .//w:sdt/w:sdtPr/w:tag";

    /**
     * 书签开始标记的 XPath
     */
    private static final String BOOKMARK_START_XPATH =
            "declare namespace w='" + W_NS + "' .//w:bookmarkStart";

    /**
     * 单元格宽度 XPath
     */
    private static final String CELL_WIDTH_XPATH =
            "declare namespace w='" + W_NS + "' ./w:tcPr/w:tcW";

    /**
     * 单元格跨列数 XPath
     */
    private static final String CELL_GRID_SPAN_XPATH =
            "declare namespace w='" + W_NS + "' ./w:tcPr/w:gridSpan";

    /**
     * 表格列宽 XPath
     */
    private static final String GRID_COL_XPATH =
            "declare namespace w='" + W_NS + "' ./w:tblGrid/w:gridCol";

    /**
     * 书签结束标记的 XPath
     */
    private static final String BOOKMARK_END_XPATH =
            "declare namespace w='" + W_NS + "' .//w:bookmarkEnd";

    /**
     * 图片节点的 XPath（DrawingML）
     */
    private static final String DRAWING_XPATH =
            "declare namespace w='" + W_NS + "' .//w:drawing";

    /**
     * 图片节点的 XPath（VML，兼容旧文档）
     */
    private static final String PICT_XPATH =
            "declare namespace w='" + W_NS + "' .//w:pict";

    // endregion

    // region 构造方法
    // ===================================
    // 构造方法
    // ===================================

    /**
     * 工具类禁止实例化
     */
    private DocxLockHelper() {
    }

    // endregion

    // region 锁定区操作
    // ===================================
    // 锁定区操作
    // ===================================

    /**
     * 按内容控件 tag 设置锁定状态
     *
     * @param doc    docx 文档
     * @param tag    内容控件 tag（如 LOCK_1）
     * @param locked true=锁定内容（sdtContentLocked），false=解锁
     * @return 是否找到并修改了目标内容控件
     */
    public static boolean setLock(XWPFDocument doc, String tag, boolean locked) {
        if (doc == null || tag == null || tag.isBlank()) {
            return false;
        }
        XmlObject body = doc.getDocument().getBody();
        XmlObject[] tagElements = body.selectPath(TAG_XPATH);
        boolean found = false;
        for (XmlObject tagElement : tagElements) {
            if (!tag.equals(attribute(tagElement, "val"))) {
                continue;
            }
            CTSdtPr sdtPr = parentSdtPr(tagElement);
            if (sdtPr == null) {
                continue;
            }
            CTLock lock = sdtPr.isSetLock() ? sdtPr.getLock() : sdtPr.addNewLock();
            lock.setVal(locked ? STLock.SDT_CONTENT_LOCKED : STLock.UNLOCKED);
            found = true;
        }
        return found;
    }

    /**
     * 查询书签所在（最近一层）内容控件的 tag
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 内容控件 tag；书签不存在或不在内容控件内时返回 null
     */
    public static String findEnclosingTag(XWPFDocument doc, String bookmarkName) {
        XmlObject start = findBookmarkStart(doc, bookmarkName);
        if (start == null) {
            return null;
        }
        try (XmlCursor cursor = start.newCursor()) {
            while (cursor.toParent()) {
                QName name = cursor.getName();
                if (name == null
                        || !W_NS.equals(name.getNamespaceURI())
                        || !"sdt".equals(name.getLocalPart())) {
                    continue;
                }
                CTSdtPr sdtPr = sdtPrOfSdt(cursor.getObject());
                if (sdtPr != null && sdtPr.isSetTag()) {
                    String value = sdtPr.getTag().getVal();
                    return value == null || value.isBlank() ? null : value;
                }
                return null;
            }
        }
        return null;
    }

    // endregion

    // region 书签与签名图片
    // ===================================
    // 书签与签名图片
    // ===================================

    /**
     * 判断文档中是否存在指定书签
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 是否存在
     */
    public static boolean hasBookmark(XWPFDocument doc, String bookmarkName) {
        return findBookmarkStart(doc, bookmarkName) != null;
    }

    /**
     * 查询签名位所在表格单元格的可用宽度（单位：磅）
     * <p>
     * 优先读取单元格 w:tcW；自动宽度时退回到 w:tblGrid 对应列宽。
     * 书签不在表格内时返回 null，调用方使用默认图片宽度。
     * </p>
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 单元格宽度（磅）；无法确定时返回 null
     */
    public static Double findTableCellWidthPoints(XWPFDocument doc, String bookmarkName) {
        XmlObject start = findBookmarkStart(doc, bookmarkName);
        if (start == null) {
            return null;
        }
        XmlObject cell = ancestor(start, "tc");
        if (cell == null) {
            return null;
        }
        Double explicit = explicitCellWidthPoints(cell);
        if (explicit != null) {
            return explicit;
        }
        return gridColumnWidthPoints(cell);
    }

    /**
     * 查找指定书签的结束标记
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 结束标记 XmlObject；不存在时返回 null
     */
    public static XmlObject findBookmarkEnd(XWPFDocument doc, String bookmarkName) {
        XmlObject start = findBookmarkStart(doc, bookmarkName);
        if (start == null) {
            return null;
        }
        String id = attribute(start, "id");
        if (id == null) {
            return null;
        }
        XmlObject[] ends = doc.getDocument().getBody().selectPath(BOOKMARK_END_XPATH);
        for (XmlObject end : ends) {
            if (id.equals(attribute(end, "id"))) {
                return end;
            }
        }
        return null;
    }

    /**
     * 删除书签范围内的签名图片
     * <p>
     * 签署时签名图片被放在书签结束标记之前，因此从结束标记向前回溯，
     * 找到第一张图片 run 即删除，避免误删书签范围内的其他图片。
     * </p>
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 是否删除了图片
     */
    public static boolean removeSignatureImage(XWPFDocument doc, String bookmarkName) {
        XmlObject end = findBookmarkEnd(doc, bookmarkName);
        if (end == null) {
            return false;
        }
        try (XmlCursor cursor = end.newCursor()) {
            while (cursor.toPrevSibling()) {
                QName name = cursor.getName();
                if (name == null) {
                    continue;
                }
                if (W_NS.equals(name.getNamespaceURI()) && "bookmarkStart".equals(name.getLocalPart())) {
                    return false;
                }
                if (W_NS.equals(name.getNamespaceURI())
                        && "r".equals(name.getLocalPart())
                        && containsPicture(cursor)) {
                    cursor.removeXml();
                    return true;
                }
            }
        }
        return false;
    }

    // endregion

    // region 内部工具方法
    // ===================================
    // 内部工具方法
    // ===================================

    /**
     * 查找书签开始标记
     *
     * @param doc          docx 文档
     * @param bookmarkName 书签名
     * @return 开始标记 XmlObject；不存在时返回 null
     */
    public static XmlObject findBookmarkStart(XWPFDocument doc, String bookmarkName) {
        if (doc == null || bookmarkName == null || bookmarkName.isBlank()) {
            return null;
        }
        XmlObject[] starts = doc.getDocument().getBody().selectPath(BOOKMARK_START_XPATH);
        for (XmlObject start : starts) {
            if (bookmarkName.equalsIgnoreCase(attribute(start, "name"))) {
                return start;
            }
        }
        return null;
    }

    /**
     * 由 tag 元素向上取所属的 sdtPr
     *
     * @param tagElement w:tag 元素
     * @return sdtPr；结构异常时返回 null
     */
    private static CTSdtPr parentSdtPr(XmlObject tagElement) {
        try (XmlCursor cursor = tagElement.newCursor()) {
            if (!cursor.toParent()) {
                return null;
            }
            XmlObject parent = cursor.getObject();
            return parent instanceof CTSdtPr ? (CTSdtPr) parent : null;
        }
    }

    /**
     * 由 sdt 元素取 sdtPr
     *
     * @param sdt 内容控件元素
     * @return sdtPr；无法识别类型时返回 null
     */
    private static CTSdtPr sdtPrOfSdt(XmlObject sdt) {
        if (sdt instanceof CTSdtBlock) {
            return ((CTSdtBlock) sdt).getSdtPr();
        }
        if (sdt instanceof CTSdtRun) {
            return ((CTSdtRun) sdt).getSdtPr();
        }
        if (sdt instanceof CTSdtCell) {
            return ((CTSdtCell) sdt).getSdtPr();
        }
        return null;
    }

    /**
     * 向上查找指定本地名的 WordprocessingML 祖先元素
     *
     * @param element   起始元素
     * @param localName 祖先本地名（如 tc/tbl）
     * @return 祖先元素；不存在时返回 null
     */
    private static XmlObject ancestor(XmlObject element, String localName) {
        try (XmlCursor cursor = element.newCursor()) {
            while (cursor.toParent()) {
                QName name = cursor.getName();
                if (name != null
                        && W_NS.equals(name.getNamespaceURI())
                        && localName.equals(name.getLocalPart())) {
                    return cursor.getObject();
                }
            }
        }
        return null;
    }

    /**
     * 读取单元格显式宽度（w:tcW，dxa）
     *
     * @param cell 单元格元素
     * @return 宽度（磅）；非固定宽度时返回 null
     */
    private static Double explicitCellWidthPoints(XmlObject cell) {
        XmlObject[] widths = cell.selectPath(CELL_WIDTH_XPATH);
        if (widths.length == 0) {
            return null;
        }
        String type = attribute(widths[0], "type");
        String width = attribute(widths[0], "w");
        if (width == null || (type != null && !"dxa".equalsIgnoreCase(type))) {
            return null;
        }
        try {
            double twips = Double.parseDouble(width);
            return twips > 0 ? twips / 20.0 : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 按表格列宽读取单元格宽度
     *
     * @param cell 单元格元素
     * @return 宽度（磅）；无法确定时返回 null
     */
    private static Double gridColumnWidthPoints(XmlObject cell) {
        int index = 0;
        try (XmlCursor cursor = cell.newCursor()) {
            while (cursor.toPrevSibling()) {
                QName name = cursor.getName();
                if (name != null
                        && W_NS.equals(name.getNamespaceURI())
                        && "tc".equals(name.getLocalPart())) {
                    index += gridSpan(cursor.getObject());
                }
            }
        }
        int span = gridSpan(cell);
        XmlObject table = ancestor(cell, "tbl");
        if (table == null) {
            return null;
        }
        XmlObject[] columns = table.selectPath(GRID_COL_XPATH);
        double twips = 0;
        for (int i = index; i < index + span && i < columns.length; i++) {
            String width = attribute(columns[i], "w");
            if (width == null) {
                continue;
            }
            try {
                twips += Double.parseDouble(width);
            } catch (NumberFormatException ignored) {
                // 忽略异常列宽
            }
        }
        return twips > 0 ? twips / 20.0 : null;
    }

    /**
     * 读取单元格跨列数
     *
     * @param cell 单元格元素
     * @return 跨列数，默认 1
     */
    private static int gridSpan(XmlObject cell) {
        XmlObject[] spans = cell.selectPath(CELL_GRID_SPAN_XPATH);
        if (spans.length == 0) {
            return 1;
        }
        String value = attribute(spans[0], "val");
        try {
            return Math.max(1, Integer.parseInt(value));
        } catch (Exception ex) {
            return 1;
        }
    }

    /**
     * 读取元素的 WordprocessingML 属性值
     *
     * @param element       元素
     * @param attributeName 属性本地名（如 val/name/id）
     * @return 属性值；不存在时返回 null
     */
    private static String attribute(XmlObject element, String attributeName) {
        if (element == null) {
            return null;
        }
        try (XmlCursor cursor = element.newCursor()) {
            return cursor.getAttributeText(new QName(W_NS, attributeName, "w"));
        }
    }

    /**
     * 判断 run 中是否包含图片节点
     *
     * @param runCursor 位于 w:r 上的游标
     * @return 是否包含图片
     */
    private static boolean containsPicture(XmlCursor runCursor) {
        XmlObject run = runCursor.getObject();
        if (run == null) {
            return false;
        }
        return run.selectPath(DRAWING_XPATH).length > 0
                || run.selectPath(PICT_XPATH).length > 0;
    }

    // endregion
}
