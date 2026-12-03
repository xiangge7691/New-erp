package com.tonghui.erp.Service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 记录 HTML 锁定校验与签名插入
 * <p>
 * 锁定粒度是元素（[data-el]）：签署时记录被锁元素的 outerHTML 哈希，
 * 后续保存逐个比对，任一变化即拒绝。
 * </p>
 */
@Service
public class DocHtmlGuard {

    // region HTML 标准化
    // ===================================
    // HTML 标准化
    // ===================================

    /**
     * 统一解析并序列化，保证记录首次落库后结构稳定
     */
    public String normalize(String html) {
        if (html == null) {
            return "";
        }
        return Jsoup.parseBodyFragment(html).body().html();
    }

    /**
     * 计算整篇 HTML 摘要
     */
    public String sha256(String html) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((html == null ? "" : html).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("计算摘要失败", ex);
        }
    }
    // endregion

    // region 锁定快照
    // ===================================
    // 锁定快照
    // ===================================

    /**
     * 对指定元素做快照
     *
     * @param html  整篇 HTML
     * @param elIds 元素ID集合
     * @return elId -> sha256(outerHTML)
     */
    public Map<String, String> snapshot(String html, Collection<String> elIds) {
        Map<String, String> result = new LinkedHashMap<>();
        Document doc = Jsoup.parseBodyFragment(html);
        for (String elId : elIds) {
            Element el = doc.selectFirst("[data-el=" + elId + "]");
            if (el != null) {
                result.put(elId, sha256(el.outerHtml()));
            }
        }
        return result;
    }

    /**
     * 校验已锁元素是否被修改
     *
     * @param html     当前 HTML
     * @param expected elId -> 期望哈希
     * @throws IllegalArgumentException 元素被修改或缺失
     */
    public void assertUnchanged(String html, Map<String, String> expected) {
        if (expected == null || expected.isEmpty()) {
            return;
        }
        Document doc = Jsoup.parseBodyFragment(html);
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            Element el = doc.selectFirst("[data-el=" + entry.getKey() + "]");
            if (el == null || !sha256(el.outerHtml()).equals(entry.getValue())) {
                changed.add(entry.getKey());
            }
        }
        if (!changed.isEmpty()) {
            throw new IllegalArgumentException("已锁定元素被修改：" + String.join("、", changed));
        }
    }
    // endregion

    // region 签名插入与定位
    // ===================================
    // 签名插入与定位
    // ===================================

    /**
     * 在指定元素内追加签名块
     *
     * @param html      整篇 HTML
     * @param elId      签名位元素ID
     * @param blockHtml 签名块 HTML
     * @return 插入后的整篇 HTML
     */
    public String insertBlock(String html, String elId, String blockHtml) {
        Document doc = Jsoup.parseBodyFragment(html);
        Element el = doc.selectFirst("[data-el=" + elId + "]");
        if (el == null) {
            throw new IllegalArgumentException("签名位元素不存在：" + elId);
        }
        el.append(blockHtml);
        return doc.body().html();
    }

    /**
     * 查找元素最近的表格（用于 AUTO 锁定）
     */
    public List<String> tableElementIds(String html, String elId) {
        Document doc = Jsoup.parseBodyFragment(html);
        Element el = doc.selectFirst("[data-el=" + elId + "]");
        List<String> ids = new ArrayList<>();
        if (el == null) {
            ids.add(elId);
            return ids;
        }
        Element table = el.closest("table");
        if (table == null) {
            ids.add(elId);
            return ids;
        }
        addId(ids, table);
        Elements descendants = table.select("[data-el]");
        for (Element child : descendants) {
            addId(ids, child);
        }
        return ids;
    }

    /**
     * 整篇所有元素ID（用于 DOC 锁定）
     */
    public List<String> allElementIds(String html) {
        Document doc = Jsoup.parseBodyFragment(html);
        List<String> ids = new ArrayList<>();
        for (Element el : doc.select("[data-el]")) {
            addId(ids, el);
        }
        return ids;
    }

    private void addId(List<String> ids, Element el) {
        String id = el.attr("data-el");
        if (!id.isEmpty() && !ids.contains(id)) {
            ids.add(id);
        }
    }
    // endregion
}
