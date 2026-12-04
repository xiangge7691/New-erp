package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.Dto.Doc.DocFileSignDtos;
import com.tonghui.erp.Data.Entity.EsignRecord;
import com.tonghui.erp.Data.mapper.EsignRecordMapper;
import com.tonghui.erp.Service.DocxSignService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * docx 文件签署接口
 * <p>
 * 运行签署页使用：在 docx 占位符处插入签名图片，并写入签名事件。
 * </p>
 */
@RestController
@RequestMapping("/api/doc/files")
public class DocFileSignController extends BaseController {

    /**
     * docx 签署服务
     */
    @Autowired
    private DocxSignService docxSignService;

    /**
     * 签名记录 Mapper
     */
    @Autowired
    private EsignRecordMapper esignRecordMapper;

    /**
     * 查询 docx 已签署记录
     *
     * 示例请求：
     * GET /api/doc/files/883/signatures
     *
     * @param fileId docx 文件ID
     * @return 已签署的签名位列表
     */
    @GetMapping("/{fileId}/signatures")
    public ApiResponse<List<Map<String, Object>>> signatures(@PathVariable Long fileId) {
        try {
            List<EsignRecord> records = esignRecordMapper.selectList(
                    new LambdaQueryWrapper<EsignRecord>()
                            .eq(EsignRecord::getBizType, "DOC_FILE")
                            .eq(EsignRecord::getBizId, fileId)
                            .eq(EsignRecord::getSignStatus, "VALID")
                            .orderByAsc(EsignRecord::getSignedTime));
            List<Map<String, Object>> data = new ArrayList<>();
            for (EsignRecord r : records) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("signNo", r.getSignNo());
                item.put("slot", r.getSlotId());
                item.put("signerName", r.getSignerName());
                item.put("signedTime", r.getSignedTime());
                item.put("blockId", r.getBlockId());
                data.add(item);
            }
            return success(data, "查询成功");
        } catch (Exception ex) {
            return exception(ex, "查询 docx 签署记录");
        }
    }

    /**
     * 撤销 docx 某个签名位的签署
     * <p>
     * 删除签名图片、解锁绑定区域，并将签署记录标记为已撤销。
     * </p>
     *
     * 示例请求：
     * DELETE /api/doc/files/883/signatures/SIGN_R1_1
     *
     * @param fileId docx 文件ID
     * @param slot   签名位
     * @return 空
     */
    @DeleteMapping("/{fileId}/signatures/{slot}")
    public ApiResponse<Void> deleteSignature(@PathVariable Long fileId, @PathVariable String slot) {
        try {
            docxSignService.deleteSignature(fileId, slot);
            return success(null, "已撤销签署");
        } catch (Exception ex) {
            return exception(ex, "撤销 docx 签署");
        }
    }

    /**
     * 查询 docx 签名位绑定与签署状态
     *
     * 示例请求：
     * GET /api/doc/files/883/sign-slots
     *
     * @param fileId docx 文件ID
     * @return 签名位配置列表（含已签状态）
     */
    @GetMapping("/{fileId}/sign-slots")
    public ApiResponse<List<DocFileSignDtos.SignSlotDto>> signSlots(@PathVariable Long fileId) {
        try {
            return success(docxSignService.listSlots(fileId), "查询成功");
        } catch (Exception ex) {
            return exception(ex, "查询 docx 签名位配置");
        }
    }

    /**
     * 保存 docx 签名位与锁定区绑定（整体覆盖）
     *
     * 示例请求：
     * PUT /api/doc/files/883/sign-slots
     * {
     *   "slots": [
     *     { "slotName": "SIGN_R1_abc", "roleCode": "R1", "meaning": "检查人", "lockTag": "LOCK_1", "sortNo": 0 }
     *   ]
     * }
     *
     * @param fileId  docx 文件ID
     * @param request 签名位列表
     * @return 空
     */
    @PutMapping("/{fileId}/sign-slots")
    public ApiResponse<Void> saveSignSlots(@PathVariable Long fileId,
                                           @RequestBody DocFileSignDtos.SaveSlotsRequest request) {
        try {
            docxSignService.saveSlots(fileId, request == null ? null : request.getSlots());
            return success(null, "保存成功");
        } catch (Exception ex) {
            return exception(ex, "保存 docx 签名位配置");
        }
    }

    /**
     * 在 docx 指定签名位插入签名图片
     *
     * 示例请求：
     * POST /api/doc/files/883/sign
     * {
     *   "slot": "SIGN_R1_1",
     *   "password": "root",
     *   "signerPersonnelId": 12
     * }
     *
     * @param fileId docx 文件ID
     * @param body   签署参数
     * @return 签名流水号
     */
    @PostMapping("/{fileId}/sign")
    public ApiResponse<Map<String, Object>> sign(@PathVariable Long fileId,
                                                 @RequestBody Map<String, Object> body) {
        try {
            String slot = body.get("slot") == null ? null : String.valueOf(body.get("slot"));
            String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
            Long signerId = body.get("signerPersonnelId") == null
                    ? null : Long.valueOf(String.valueOf(body.get("signerPersonnelId")));
            String signNo = docxSignService.signFile(fileId, slot, password, signerId);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("signNo", signNo);
            data.put("fileId", fileId);
            return success(data, "签署成功");
        } catch (Exception ex) {
            return exception(ex, "docx 签署");
        }
    }
}
