package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Data.Entity.DocRecord;
import com.tonghui.erp.Data.Entity.EsignRecord;
import com.tonghui.erp.Service.DocRecordService;
import org.springframework.beans.factory.annotation.Autowired;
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

import java.util.List;

/**
 * Word 记录实例控制器
 * <p>
 * 接口清单：
 * 1.  POST /api/doc/records                     创建记录
 * 2.  GET  /api/doc/records                     分页列表
 * 3.  GET  /api/doc/records/{id}                详情
 * 4.  PUT  /api/doc/records/{id}/html           保存 HTML（锁定校验）
 * 5.  POST /api/doc/records/{id}/sign           签署
 * 6.  GET  /api/doc/records/{id}/signatures     签名列表
 * 7.  GET  /api/doc/records/{id}/signatures/{signNo}/image 签名图
 * 8.  POST /api/doc/records/{id}/lock           整篇锁定
 * 9.  GET  /api/doc/records/{id}/verify         验签
 * </p>
 */
@RestController
@RequestMapping("/api/doc/records")
public class DocRecordController extends BaseController {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private DocRecordService docRecordService;

    // endregion

    // region 创建与查询
    // ===================================
    // 创建与查询
    // ===================================

    /**
     * 按模板创建记录
     *
     * 示例请求：
     * POST /api/doc/records
     * { "templateId": 1, "title": "腰痹康丸饮片干燥粉碎记录", "bizType": "PERSONNEL_FILE", "bizId": 100 }
     *
     * @param dto 创建请求
     * @return 记录
     */
    @PostMapping
    public ApiResponse<DocRecord> create(@RequestBody DocDtos.RecordCreate dto) {
        try {
            return success(docRecordService.create(dto), "记录已创建");
        } catch (Exception ex) {
            return exception(ex, "创建记录");
        }
    }

    /**
     * 分页查询记录
     *
     * 示例请求：
     * GET /api/doc/records?pageIndex=0&pageSize=20&keyword=粉碎&status=DRAFT
     *
     * @param pageIndex 页码
     * @param pageSize  每页数量
     * @param keyword   编号/标题关键字
     * @param status    状态
     * @return 分页结果
     */
    @GetMapping
    public ApiResponse<PagedResult<DocRecord>> list(
            @RequestParam(defaultValue = "0") int pageIndex,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        try {
            PageRequestDto request = new PageRequestDto();
            request.setPageIndex(pageIndex);
            request.setPageSize(pageSize);
            request.validateAndFix();
            return success(docRecordService.page(request, keyword, status));
        } catch (Exception ex) {
            return exception(ex, "查询记录列表");
        }
    }

    /**
     * 记录详情
     *
     * 示例请求：
     * GET /api/doc/records/1
     *
     * @param id 记录ID
     * @return 记录 + 配置 + 页面 + 签名
     */
    @GetMapping("/{id}")
    public ApiResponse<DocDtos.RecordDetail> detail(@PathVariable Long id) {
        try {
            return success(docRecordService.detail(id));
        } catch (Exception ex) {
            return exception(ex, "查询记录详情");
        }
    }
    // endregion

    // region 保存与签署
    // ===================================
    // 保存与签署
    // ===================================

    /**
     * 保存记录 HTML（已锁定元素不可修改）
     *
     * 示例请求：
     * PUT /api/doc/records/1/html
     * { "html": "<div class=\"docx-doc\">…</div>" }
     *
     * @param id  记录ID
     * @param dto HTML
     * @return 记录
     */
    @PutMapping("/{id}/html")
    public ApiResponse<DocRecord> saveHtml(@PathVariable Long id, @RequestBody DocDtos.HtmlSave dto) {
        try {
            return success(docRecordService.saveHtml(id, dto == null ? null : dto.getHtml()), "已保存");
        } catch (Exception ex) {
            return exception(ex, "保存记录");
        }
    }

    /**
     * 签署签名位
     *
     * 示例请求：
     * POST /api/doc/records/1/sign
     * { "slotId": "S1", "password": "******", "signerPersonnelId": 100 }
     *
     * @param id      记录ID
     * @param request 签署请求
     * @return 签署结果（新HTML、状态、锁定项）
     */
    @PostMapping("/{id}/sign")
    public ApiResponse<DocDtos.SignResult> sign(@PathVariable Long id,
                                                @RequestBody DocDtos.SignRequest request) {
        try {
            return success(docRecordService.sign(id, request), "签署成功");
        } catch (Exception ex) {
            return exception(ex, "签署");
        }
    }

    /**
     * 整篇锁定（管理员）
     *
     * 示例请求：
     * POST /api/doc/records/1/lock
     *
     * @param id 记录ID
     * @return 是否成功
     */
    @PostMapping("/{id}/lock")
    public ApiResponse<Boolean> lock(@PathVariable Long id) {
        try {
            docRecordService.lock(id);
            return success(Boolean.TRUE, "记录已锁定");
        } catch (Exception ex) {
            return exception(ex, "锁定记录");
        }
    }
    // endregion

    // region 签名与验签
    // ===================================
    // 签名与验签
    // ===================================

    /**
     * 签名列表
     *
     * 示例请求：
     * GET /api/doc/records/1/signatures
     *
     * @param id 记录ID
     * @return 签名记录
     */
    @GetMapping("/{id}/signatures")
    public ApiResponse<List<EsignRecord>> signatures(@PathVariable Long id) {
        try {
            return success(docRecordService.listSignatures(id));
        } catch (Exception ex) {
            return exception(ex, "查询签名列表");
        }
    }

    /**
     * 签名图片
     *
     * 示例请求：
     * GET /api/doc/records/1/signatures/ES-20261203-0001/image
     *
     * @param id     记录ID
     * @param signNo 签名流水号
     * @return 图片二进制
     */
    @GetMapping("/{id}/signatures/{signNo}/image")
    public ResponseEntity<byte[]> signImage(@PathVariable Long id, @PathVariable String signNo) {
        try {
            byte[] bytes = docRecordService.readSignImage(signNo);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(docRecordService.signImageContentType(signNo)))
                    .body(bytes);
        } catch (Exception ex) {
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * 验签
     *
     * 示例请求：
     * GET /api/doc/records/1/verify
     *
     * @param id 记录ID
     * @return 验签结果
     */
    @GetMapping("/{id}/verify")
    public ApiResponse<DocDtos.VerifyResult> verify(@PathVariable Long id) {
        try {
            return success(docRecordService.verify(id));
        } catch (Exception ex) {
            return exception(ex, "验签");
        }
    }
    // endregion
}
