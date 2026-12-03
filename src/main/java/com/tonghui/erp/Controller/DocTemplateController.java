package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Data.Entity.DocTemplate;
import com.tonghui.erp.Data.Entity.DocTemplateVersion;
import com.tonghui.erp.Data.Entity.FileInfo;
import com.tonghui.erp.Service.DocTemplateService;
import com.tonghui.erp.Service.DocxConfigWriter;
import com.tonghui.erp.Service.DocxParserService;
import com.tonghui.erp.Service.FileInfoService;
import com.tonghui.erp.Service.FileStorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Word 记录模板控制器
 * <p>
 * 接口清单：
 * 1.  POST   /api/doc/templates/parse          上传 docx 并解析
 * 2.  POST   /api/doc/templates                新建模板草稿
 * 3.  PUT    /api/doc/templates/{id}           保存模板草稿
 * 4.  POST   /api/doc/templates/{id}/publish   发布
 * 5.  POST   /api/doc/templates/{id}/disable   停用
 * 6.  GET    /api/doc/templates                分页列表
 * 7.  GET    /api/doc/templates/{id}           详情
 * 8.  GET    /api/doc/templates/{id}/versions  版本列表
 * </p>
 */
@RestController
@RequestMapping("/api/doc/templates")
public class DocTemplateController extends BaseController {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private DocxParserService docxParserService;

    @Autowired
    private DocTemplateService docTemplateService;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private FileInfoService fileInfoService;

    @Autowired
    private DocxConfigWriter docxConfigWriter;

    // endregion

    // region 解析
    // ===================================
    // 解析
    // ===================================

    /**
     * 上传 docx 并解析为 HTML（含 data-el）与页面设置
     *
     * 示例请求：
     * POST /api/doc/templates/parse
     * Content-Type: multipart/form-data
     * file: 记录模板.docx
     *
     * @param file docx 文件
     * @return 解析结果（fileId/html/page/elementCount/warnings）
     */
    @PostMapping("/parse")
    public ApiResponse<DocDtos.ParseResult> parse(@RequestParam("file") MultipartFile file) {
        try {
            if (file == null || file.isEmpty()) {
                return ApiResponse.badRequest("请选择 docx 文件");
            }
            String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            if (!name.toLowerCase().endsWith(".docx")) {
                return ApiResponse.badRequest("只支持 .docx 文件（旧版 .doc 请先另存为 .docx）");
            }
            if (file.getSize() > 30 * 1024 * 1024L) {
                return ApiResponse.badRequest("文件不能超过 30MB");
            }

            DocxParserService.ParseResult parsed = docxParserService.parse(file.getInputStream());

            MultipartFile storeFile = file;
            if (file.getContentType() == null
                    || "application/octet-stream".equalsIgnoreCase(file.getContentType())) {
                storeFile = new com.tonghui.erp.Common.utils.ContentTypeMultipartFile(
                        file, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            }
            FileInfo fileInfo = fileStorageService.uploadFile(storeFile, "DOC_TEMPLATE", name);
            fileInfoService.save(fileInfo);

            DocDtos.ParseResult result = new DocDtos.ParseResult();
            result.setFileId(fileInfo.getFileId());
            result.setHtml(parsed.html);
            result.setPage(parsed.page);
            result.setElementCount(parsed.elementCount);
            result.setWarnings(parsed.warnings);
            return success(result, "解析完成");
        } catch (Exception ex) {
            return exception(ex, "解析 Word 模板");
        }
    }
    /**
     * 按已有文件ID解析 docx（不重复存储文件）
     *
     * 示例请求：
     * POST /api/doc/templates/parse-file?fileId=883
     *
     * @param fileId 文件ID（业务附件）
     * @return 解析结果，fileId 原样返回
     */
    @PostMapping("/parse-file")
    public ApiResponse<DocDtos.ParseResult> parseFile(
            @RequestParam(value = "fileId", required = false) Long fileId,
            @RequestBody(required = false) java.util.Map<String, Object> body) {
        try {
            Long id = fileId;
            if (id == null && body != null && body.get("fileId") != null) {
                id = Long.valueOf(String.valueOf(body.get("fileId")));
            }
            if (id == null) {
                return ApiResponse.badRequest("fileId 不能为空");
            }
            FileInfo info = fileInfoService.getById(id);
            if (info == null) {
                return ApiResponse.badRequest("文件不存在：" + id);
            }
            DocxParserService.ParseResult parsed;
            try (InputStream in = fileInfoService.getFileInputStream(id)) {
                parsed = docxParserService.parse(in);
            }
            DocDtos.ParseResult result = new DocDtos.ParseResult();
            result.setFileId(id);
            result.setHtml(parsed.html);
            result.setPage(parsed.page);
            result.setElementCount(parsed.elementCount);
            result.setWarnings(parsed.warnings);
            return success(result, "解析完成");
        } catch (Exception ex) {
            return exception(ex, "解析 Word 模板");
        }
    }
    // endregion

    // region 模板维护
    // ===================================
    // 模板维护
    // ===================================

    /**
     * 新建模板草稿
     *
     * 示例请求：
     * POST /api/doc/templates
     * {
     *   "sourceFileId": 1001,
     *   "code": "SOR-PM-112",
     *   "name": "腰痹康丸饮片干燥粉碎记录",
     *   "category": "批记录",
     *   "html": "<h1 data-el=\"e1\">…</h1>",
     *   "configJson": "{\"roles\":[],\"locks\":[],\"slots\":[]}",
     *   "pageJson": "{\"w\":16838,\"h\":11906,\"orient\":\"landscape\",...}"
     * }
     *
     * @param dto 模板保存请求
     * @return 模板详情
     */
    @PostMapping
    public ApiResponse<DocDtos.TemplateDetail> create(@RequestBody DocDtos.TemplateSave dto) {
        try {
            return success(docTemplateService.create(dto), "模板已创建");
        } catch (Exception ex) {
            return exception(ex, "创建模板");
        }
    }

    /**
     * 保存模板草稿
     *
     * 示例请求：
     * PUT /api/doc/templates/1
     * { "code": "...", "name": "...", "html": "...", "configJson": "...", "pageJson": "..." }
     *
     * @param id  模板ID
     * @param dto 模板保存请求
     * @return 模板详情
     */
    @PutMapping("/{id}")
    public ApiResponse<DocDtos.TemplateDetail> update(@PathVariable Long id,
                                                      @RequestBody DocDtos.TemplateSave dto) {
        try {
            return success(docTemplateService.update(id, dto), "模板已保存");
        } catch (Exception ex) {
            return exception(ex, "保存模板");
        }
    }

    /**
     * 发布模板
     *
     * 示例请求：
     * POST /api/doc/templates/1/publish
     *
     * @param id 模板ID
     * @return 模板详情
     */
    @PostMapping("/{id}/publish")
    public ApiResponse<DocDtos.TemplateDetail> publish(@PathVariable Long id) {
        try {
            return success(docTemplateService.publish(id), "模板已发布");
        } catch (Exception ex) {
            return exception(ex, "发布模板");
        }
    }

    /**
     * 停用模板
     *
     * 示例请求：
     * POST /api/doc/templates/1/disable
     *
     * @param id 模板ID
     * @return 是否成功
     */
    @PostMapping("/{id}/disable")
    public ApiResponse<Boolean> disable(@PathVariable Long id) {
        try {
            docTemplateService.disable(id);
            return success(Boolean.TRUE, "模板已停用");
        } catch (Exception ex) {
            return exception(ex, "停用模板");
        }
    }
    // endregion

    // region 查询
    // ===================================
    // 查询
    // ===================================

    /**
     * 分页查询模板
     *
     * 示例请求：
     * GET /api/doc/templates?pageIndex=0&pageSize=20&keyword=粉碎
     *
     * @param pageIndex 页码（从0开始）
     * @param pageSize  每页数量
     * @param keyword   名称/编码关键字
     * @return 分页结果
     */
    @GetMapping
    public ApiResponse<PagedResult<DocTemplate>> list(
            @RequestParam(defaultValue = "0") int pageIndex,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword) {
        try {
            PageRequestDto request = new PageRequestDto();
            request.setPageIndex(pageIndex);
            request.setPageSize(pageSize);
            request.validateAndFix();
            return success(docTemplateService.page(request, keyword));
        } catch (Exception ex) {
            return exception(ex, "查询模板列表");
        }
    }

    /**
     * 模板详情
     *
     * 示例请求：
     * GET /api/doc/templates/1
     *
     * @param id 模板ID
     * @return 模板 + 当前版本
     */
    @GetMapping("/{id}")
    public ApiResponse<DocDtos.TemplateDetail> detail(@PathVariable Long id) {
        try {
            return success(docTemplateService.detail(id));
        } catch (Exception ex) {
            return exception(ex, "查询模板详情");
        }
    }

    /**
     * 版本列表
     *
     * 示例请求：
     * GET /api/doc/templates/1/versions
     *
     * @param id 模板ID
     * @return 版本列表
     */
    @GetMapping("/{id}/versions")
    public ApiResponse<List<DocTemplateVersion>> versions(@PathVariable Long id) {
        try {
            return success(docTemplateService.versions(id));
        } catch (Exception ex) {
            return exception(ex, "查询模板版本");
        }
    }

    /**
     * 下载内嵌模板配置的 docx
     *
     * 示例请求：
     * GET /api/doc/templates/1/docx
     *
     * @param id 模板ID
     * @return docx 文件
     */
    @GetMapping("/{id}/docx")
    public ResponseEntity<byte[]> downloadDocx(@PathVariable Long id) {
        try {
            DocDtos.TemplateDetail detail = docTemplateService.detail(id);
            DocTemplate template = detail.getTemplate();
            DocTemplateVersion version = detail.getVersion();
            if (template == null || template.getSourceFileId() == null) {
                return ResponseEntity.notFound().build();
            }
            byte[] source;
            try (InputStream in = fileInfoService.getFileInputStream(template.getSourceFileId())) {
                source = in.readAllBytes();
            }
            byte[] output = docxConfigWriter.embed(source, version == null ? null : version.getConfigJson());
            String fileName = URLEncoder.encode(
                    (template.getName() == null ? "template" : template.getName()) + "-esign.docx",
                    StandardCharsets.UTF_8).replace("+", "%20");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName)
                    .contentType(MediaType.parseMediaType(
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                    .body(output);
        } catch (Exception ex) {
            return ResponseEntity.notFound().build();
        }
    }
    // endregion
}
