package com.tonghui.erp.Service;

import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHeight;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGrid;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGridCol;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTVMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Word（.docx）解析服务
 * <p>
 * 使用 Apache POI 读取正文段落/表格、页面设置（纸张、方向、页边距）、
 * 表格列宽/行高/合并单元格，输出带 data-el 的 HTML 片段与页面信息。
 * </p>
 */
@Service
public class DocxParserService {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /** 默认 A4 纵向宽（twips） */
    private static final int DEFAULT_W = 11906;
    /** 默认 A4 纵向高（twips） */
    private static final int DEFAULT_H = 16838;
    /** 默认页边距（twips，1 英寸） */
    private static final int DEFAULT_MARGIN = 1440;

    // endregion

    // region 解析入口
    // ===================================
    // 解析入口
    // ===================================

    /**
     * 解析 docx 输入流
     *
     * @param in docx 输入流
     * @return 解析结果（HTML、页面设置、元素数量、告警）
     * @throws Exception 解析失败
     */
    public ParseResult parse(InputStream in) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(in)) {
            ParseContext ctx = new ParseContext();
            ctx.page = readPage(doc);

            StringBuilder html = new StringBuilder();
            for (org.apache.poi.xwpf.usermodel.IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph) {
                    html.append(renderParagraph((XWPFParagraph) element, ctx, true));
                } else if (element instanceof XWPFTable) {
                    html.append(renderTable((XWPFTable) element, ctx));
                }
            }

            int pictures = doc.getAllPictures() == null ? 0 : doc.getAllPictures().size();
            if (pictures > 0) {
                ctx.warnings.add("文档包含 " + pictures + " 张图片，当前版本未渲染图片");
            }

            ParseResult result = new ParseResult();
            result.html = html.toString();
            result.page = ctx.page;
            result.elementCount = ctx.seq;
            result.warnings = ctx.warnings;
            return result;
        }
    }
    // endregion

    // region 页面设置
    // ===================================
    // 页面设置
    // ===================================

    /**
     * 读取纸张大小/方向/页边距
     */
    private DocDtos.Page readPage(XWPFDocument doc) {
        DocDtos.Page page = new DocDtos.Page();
        page.setW(DEFAULT_W);
        page.setH(DEFAULT_H);
        page.setOrient("portrait");
        DocDtos.Margin margin = new DocDtos.Margin();
        margin.setTop(DEFAULT_MARGIN);
        margin.setRight(DEFAULT_MARGIN);
        margin.setBottom(DEFAULT_MARGIN);
        margin.setLeft(DEFAULT_MARGIN);
        page.setMargin(margin);

        CTBody body = doc.getDocument().getBody();
        CTSectPr sectPr = body == null ? null : body.getSectPr();
        if (sectPr != null) {
            CTPageSz sz = sectPr.getPgSz();
            if (sz != null) {
                page.setW(toInt(sz.getW(), DEFAULT_W));
                page.setH(toInt(sz.getH(), DEFAULT_H));
                if (sz.getOrient() == STPageOrientation.LANDSCAPE) {
                    page.setOrient("landscape");
                }
            }
            CTPageMar mar = sectPr.getPgMar();
            if (mar != null) {
                margin.setTop(toInt(mar.getTop(), DEFAULT_MARGIN));
                margin.setRight(toInt(mar.getRight(), DEFAULT_MARGIN));
                margin.setBottom(toInt(mar.getBottom(), DEFAULT_MARGIN));
                margin.setLeft(toInt(mar.getLeft(), DEFAULT_MARGIN));
            }
        }
        page.setOrient(page.getW() > page.getH() ? "landscape" : "portrait");
        return page;
    }
    // endregion

    // region 段落渲染
    // ===================================
    // 段落渲染
    // ===================================

    /**
     * 渲染段落
     *
     * @param p     段落
     * @param ctx   解析上下文
     * @param withId 是否分配 data-el（表格单元格内的段落不分配）
     */
    private String renderParagraph(XWPFParagraph p, ParseContext ctx, boolean withId) {
        String text = paragraphText(p);
        if (text.isEmpty()) {
            return withId ? "<p data-el=\"" + ctx.nextId() + "\" class=\"docx-empty\"></p>" : "";
        }

        double size = maxFontSize(p);
        boolean bold = hasBold(p);
        String align = alignOf(p);
        String styleId = p.getStyle() == null ? "" : p.getStyle();
        boolean heading = styleId.toLowerCase().contains("heading") || styleId.contains("标题");

        StringBuilder style = new StringBuilder();
        if (align != null) {
            style.append("text-align:").append(align).append(';');
        }
        if (size > 0 && Math.abs(size - 10.5) > 0.6) {
            style.append("font-size:").append(trimNumber(size)).append("pt;");
        }
        if (bold) {
            style.append("font-weight:700;");
        }

        String tag;
        if (size >= 16 || (heading && size >= 12)) {
            tag = "h1";
        } else if (size >= 12 || heading) {
            tag = "h2";
        } else {
            tag = "p";
        }

        StringBuilder out = new StringBuilder();
        out.append('<').append(tag);
        if (withId) {
            out.append(" data-el=\"").append(ctx.nextId()).append('"');
        }
        if (style.length() > 0) {
            out.append(" style=\"").append(style).append('"');
        }
        out.append('>').append(escape(text).replace("\n", "<br/>")).append("</").append(tag).append('>');
        return out.toString();
    }

    /**
     * 段落文本（保留制表符与换行）
     */
    private String paragraphText(XWPFParagraph p) {
        StringBuilder sb = new StringBuilder();
        for (XWPFRun run : p.getRuns()) {
            String t = run.text();
            if (t != null) {
                sb.append(t);
            }
        }
        return sb.toString().replace("\u000B", "\n").trim();
    }

    /**
     * 段落最大字号（pt）
     */
    private double maxFontSize(XWPFParagraph p) {
        double max = 0;
        for (XWPFRun run : p.getRuns()) {
            Double size = run.getFontSizeAsDouble();
            if (size != null && size > max) {
                max = size;
            }
        }
        return max;
    }

    /**
     * 段落是否加粗
     */
    private boolean hasBold(XWPFParagraph p) {
        for (XWPFRun run : p.getRuns()) {
            if (run.isBold()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 段落对齐
     */
    private String alignOf(XWPFParagraph p) {
        ParagraphAlignment alignment = p.getAlignment();
        if (alignment == ParagraphAlignment.CENTER) {
            return "center";
        }
        if (alignment == ParagraphAlignment.RIGHT) {
            return "right";
        }
        if (alignment == ParagraphAlignment.BOTH) {
            return "justify";
        }
        return null;
    }
    // endregion

    // region 表格渲染
    // ===================================
    // 表格渲染
    // ===================================

    /**
     * 渲染表格（处理 gridSpan / vMerge / 列宽 / 行高）
     */
    private String renderTable(XWPFTable table, ParseContext ctx) {
        StringBuilder out = new StringBuilder();
        out.append("<table data-el=\"").append(ctx.nextId()).append("\" style=\"width:100%;table-layout:fixed\">");

        // 列宽
        CTTblGrid grid = table.getCTTbl().getTblGrid();
        if (grid != null && !grid.getGridColList().isEmpty()) {
            long total = 0;
            List<Long> widths = new ArrayList<>();
            for (CTTblGridCol col : grid.getGridColList()) {
                long w = toLong(col.getW());
                widths.add(w);
                total += w;
            }
            if (total > 0) {
                out.append("<colgroup>");
                for (Long w : widths) {
                    double pct = w * 100.0 / total;
                    out.append("<col style=\"width:").append(String.format("%.2f", pct)).append("%\"/>");
                }
                out.append("</colgroup>");
            }
        }

        // 逐行处理合并
        Map<Integer, Cell> active = new HashMap<>();
        for (XWPFTableRow row : table.getRows()) {
            Map<Integer, Cell> next = new HashMap<>();
            List<Cell> emitted = new ArrayList<>();
            int col = 0;

            for (XWPFTableCell tc : row.getTableCells()) {
                CTTc ctTc = tc.getCTTc();
                CTTcPr tcPr = ctTc.getTcPr();
                int gridSpan = 1;
                if (tcPr != null && tcPr.getGridSpan() != null) {
                    gridSpan = toInt(tcPr.getGridSpan().getVal(), 1);
                }
                boolean restart = false;
                boolean cont = false;
                if (tcPr != null && tcPr.getVMerge() != null) {
                    CTVMerge merge = tcPr.getVMerge();
                    STMerge.Enum val = merge.getVal();
                    restart = val == STMerge.RESTART;
                    cont = val == STMerge.CONTINUE;
                }

                if (cont && active.containsKey(col)) {
                    Cell cell = active.get(col);
                    cell.rowSpan++;
                    for (int k = 0; k < gridSpan; k++) {
                        next.put(col + k, cell);
                    }
                    col += gridSpan;
                    continue;
                }

                Cell cell = new Cell();
                cell.colSpan = gridSpan;
                cell.rowSpan = 1;
                cell.valign = verticalAlignOf(tcPr);
                cell.html = renderCellContent(tc, ctx);
                emitted.add(cell);
                for (int k = 0; k < gridSpan; k++) {
                    next.put(col + k, cell);
                }
                col += gridSpan;
            }

            // 行高
            String rowStyle = "";
            if (row.getCtRow() != null && row.getCtRow().getTrPr() != null
                    && !row.getCtRow().getTrPr().getTrHeightList().isEmpty()) {
                CTHeight h = row.getCtRow().getTrPr().getTrHeightList().get(0);
                int twips = toInt(h.getVal(), 0);
                if (twips > 0) {
                    rowStyle = " style=\"height:" + Math.round(twips / 1440.0 * 96) + "px\"";
                }
            }

            out.append("<tr").append(rowStyle).append('>');
            for (Cell cell : emitted) {
                out.append("<td data-el=\"").append(ctx.nextId()).append('"');
                if (cell.colSpan > 1) {
                    out.append(" colspan=\"").append(cell.colSpan).append('"');
                }
                if (cell.rowSpan > 1) {
                    out.append(" rowspan=\"").append(cell.rowSpan).append('"');
                }
                if (cell.valign != null && !cell.valign.isEmpty()) {
                    out.append(" style=\"vertical-align:").append(cell.valign).append('"');
                }
                out.append('>').append(cell.html).append("</td>");
            }
            out.append("</tr>");
            active = next;
        }

        out.append("</table>");
        return out.toString();
    }

    /**
     * 单元格内容（段落，不分配 data-el）
     */
    private String renderCellContent(XWPFTableCell tc, ParseContext ctx) {
        StringBuilder sb = new StringBuilder();
        for (XWPFParagraph p : tc.getParagraphs()) {
            String text = paragraphText(p);
            if (text.isEmpty()) {
                continue;
            }
            double size = maxFontSize(p);
            String align = alignOf(p);
            StringBuilder style = new StringBuilder();
            if (align != null) {
                style.append("text-align:").append(align).append(';');
            }
            if (size > 0 && Math.abs(size - 10.5) > 0.6) {
                style.append("font-size:").append(trimNumber(size)).append("pt;");
            }
            if (hasBold(p)) {
                style.append("font-weight:700;");
            }
            sb.append("<p");
            if (style.length() > 0) {
                sb.append(" style=\"").append(style).append('"');
            }
            sb.append('>').append(escape(text).replace("\n", "<br/>")).append("</p>");
        }
        return sb.toString();
    }

    /**
     * 单元格垂直对齐
     */
    private String verticalAlignOf(CTTcPr tcPr) {
        if (tcPr == null || tcPr.getVAlign() == null) {
            return "";
        }
        String v = String.valueOf(tcPr.getVAlign().getVal()).toLowerCase();
        if (v.contains("center")) {
            return "middle";
        }
        if (v.contains("bottom")) {
            return "bottom";
        }
        return "";
    }
    // endregion

    // region 工具方法
    // ===================================
    // 工具方法
    // ===================================

    private static int toInt(Object value, int def) {
        if (value == null) {
            return def;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private static long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.01) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format("%.1f", v);
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
    // endregion

    // region 内部类
    // ===================================
    // 内部类
    // ===================================

    /** 解析上下文 */
    private static class ParseContext {
        int seq = 0;
        DocDtos.Page page;
        List<String> warnings = new ArrayList<>();

        String nextId() {
            return "e" + (++seq);
        }
    }

    /** 表格单元格 */
    private static class Cell {
        int colSpan = 1;
        int rowSpan = 1;
        String valign = "";
        String html = "";
    }

    /** 解析结果 */
    public static class ParseResult {
        public String html;
        public DocDtos.Page page;
        public int elementCount;
        public List<String> warnings;
    }
    // endregion
}
