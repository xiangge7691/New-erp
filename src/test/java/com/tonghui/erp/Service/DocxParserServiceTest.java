package com.tonghui.erp.Service;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * docx 解析服务测试
 */
class DocxParserServiceTest {

    /**
     * 解析示例粉碎记录，验证页面方向、元素ID与表格渲染
     */
    @Test
    void parseSampleDocx() throws Exception {
        Path file = Path.of("docs/粉碎记录模板_已填写.docx");
        assertTrue(Files.exists(file), "示例文件不存在: " + file.toAbsolutePath());

        DocxParserService service = new DocxParserService();
        DocxParserService.ParseResult result;
        try (InputStream in = Files.newInputStream(file)) {
            result = service.parse(in);
        }

        assertNotNull(result.html);
        assertTrue(result.html.contains("data-el="), "HTML 应包含 data-el");
        assertTrue(result.elementCount > 10, "元素数量应大于 10");
        assertEquals("landscape", result.page.getOrient(), "示例应为横向 A4");
        assertTrue(result.html.contains("<table"), "应渲染表格");
    }
}
