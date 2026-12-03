package com.tonghui.erp.Service;

import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * docx 配置写入服务
 * <p>
 * 把模板配置写入 OPC 自定义部件 customXml/esignConfig.xml，
 * 并补 Content_Types 与 document.xml.rels 关系，使 Word 文件本身携带配置，
 * 再次上传时可识别。
 * </p>
 */
@Service
public class DocxConfigWriter {

    // region 常量
    // ===================================
    // 常量
    // ===================================

    /** 配置部件名 */
    private static final String CONFIG_PART = "customXml/esignConfig.xml";
    /** 配置部件内容类型 */
    private static final String CONFIG_CONTENT_TYPE = "application/xml";
    /** customXml 关系类型 */
    private static final String REL_TYPE =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/customXml";

    // endregion

    // region 写入
    // ===================================
    // 写入
    // ===================================

    /**
     * 把配置 JSON 写入 docx
     *
     * @param docx       原始 docx 字节
     * @param configJson 模板配置 JSON
     * @return 新 docx 字节
     * @throws Exception 读写失败
     */
    public byte[] embed(byte[] docx, String configJson) throws Exception {
        Map<String, byte[]> entries = readEntries(docx);
        List<String> order = new ArrayList<>(entries.keySet());

        String base64 = Base64.getEncoder().encodeToString(
                (configJson == null ? "{}" : configJson).getBytes(StandardCharsets.UTF_8));
        String configXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<esign:config xmlns:esign=\"urn:tonghui:esign\">" + base64 + "</esign:config>";
        entries.put(CONFIG_PART, configXml.getBytes(StandardCharsets.UTF_8));
        order.add(CONFIG_PART);

        // Content_Types 增加 Override
        String contentTypes = new String(entries.getOrDefault("[Content_Types].xml", new byte[0]),
                StandardCharsets.UTF_8);
        if (!contentTypes.contains("PartName=\"/" + CONFIG_PART + "\"")) {
            contentTypes = contentTypes.replace("</Types>",
                    "<Override PartName=\"/" + CONFIG_PART + "\" ContentType=\"" + CONFIG_CONTENT_TYPE + "\"/></Types>");
        }
        entries.put("[Content_Types].xml", contentTypes.getBytes(StandardCharsets.UTF_8));

        // document.xml.rels 增加关系
        String relsName = "word/_rels/document.xml.rels";
        String rels = new String(entries.getOrDefault(relsName, new byte[0]), StandardCharsets.UTF_8);
        if (rels.isEmpty()) {
            rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>";
        }
        if (!rels.contains("../" + CONFIG_PART)) {
            rels = rels.replace("</Relationships>",
                    "<Relationship Id=\"rIdEsignCfg\" Type=\"" + REL_TYPE + "\" Target=\"../" + CONFIG_PART + "\"/></Relationships>");
        }
        entries.put(relsName, rels.getBytes(StandardCharsets.UTF_8));
        if (!order.contains(relsName)) {
            order.add(relsName);
        }

        return writeEntries(order, entries);
    }
    // endregion

    // region ZIP 读写
    // ===================================
    // ZIP 读写
    // ===================================

    private Map<String, byte[]> readEntries(byte[] docx) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(docx), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), zin.readAllBytes());
                }
                zin.closeEntry();
            }
        }
        return entries;
    }

    private byte[] writeEntries(List<String> order, Map<String, byte[]> entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (String name : order) {
                byte[] data = entries.get(name);
                if (data == null) {
                    continue;
                }
                ZipEntry entry = new ZipEntry(name);
                zos.putNextEntry(entry);
                zos.write(data);
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }
    // endregion
}
