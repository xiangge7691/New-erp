package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.Dto.Doc.DocDtos;
import com.tonghui.erp.Data.Entity.EsignProfile;
import com.tonghui.erp.Data.Entity.PersonnelFile;
import com.tonghui.erp.Service.EsignProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 电子签名档案控制器
 * <p>
 * 接口清单：
 * 1. GET  /api/esign/profile        当前登录人签名档案
 * 2. POST /api/esign/profile/image  上传/替换签名图
 * 3. GET  /api/esign/profile/image  签名图（二进制）
 * 4. POST /api/esign/profile/enable 启用
 * 5. POST /api/esign/profile/disable 停用
 * </p>
 */
@RestController
@RequestMapping("/api/esign/profile")
public class EsignProfileController extends BaseController {

    // region 依赖注入
    // ===================================
    // 依赖注入
    // ===================================

    @Autowired
    private EsignProfileService esignProfileService;

    // endregion

    // region 查询接口
    // ===================================
    // 查询接口
    // ===================================

    /**
     * 查询当前登录人的签名档案
     *
     * 示例请求：
     * GET /api/esign/profile
     *
     * @return 签名档案；未设置时返回 null
     */
    @GetMapping
    public ApiResponse<DocDtos.Profile> getProfile(
            @RequestParam(required = false) Long personnelFileId) {
        try {
            EsignProfile profile = esignProfileService.getByPersonnelOrCurrent(personnelFileId);
            PersonnelFile personnel = esignProfileService.requirePersonnel(personnelFileId);
            return success(esignProfileService.toDto(profile, personnel));
        } catch (Exception ex) {
            return exception(ex, "查询签名档案");
        }
    }

    /**
     * 下载当前登录人的签名图
     *
     * 示例请求：
     * GET /api/esign/profile/image
     *
     * @return 图片二进制
     */
    @GetMapping("/image")
    public ResponseEntity<byte[]> getImage(
            @RequestParam(required = false) Long personnelFileId) {
        try {
            EsignProfile profile = esignProfileService.getByPersonnelOrCurrent(personnelFileId);
            if (profile == null) {
                return ResponseEntity.notFound().build();
            }
            byte[] bytes = esignProfileService.readImage(profile);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(esignProfileService.imageContentType(profile)))
                    .body(bytes);
        } catch (Exception ex) {
            return ResponseEntity.notFound().build();
        }
    }

    // endregion

    // region 维护接口
    // ===================================
    // 维护接口
    // ===================================

    /**
     * 上传/替换签名图
     *
     * 示例请求：
     * POST /api/esign/profile/image
     * Content-Type: multipart/form-data
     * file: <PNG/JPEG，≤500KB，≤1000x400>
     *
     * @param file 签名图片
     * @return 签名档案
     */
    @PostMapping("/image")
    public ApiResponse<DocDtos.Profile> uploadImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Long personnelFileId) {
        try {
            EsignProfile profile = esignProfileService.saveImage(file, personnelFileId);
            PersonnelFile personnel = esignProfileService.requirePersonnel(personnelFileId);
            return success(esignProfileService.toDto(profile, personnel), "签名已保存");
        } catch (Exception ex) {
            return exception(ex, "保存签名");
        }
    }

    /**
     * 启用签名
     *
     * 示例请求：
     * POST /api/esign/profile/enable
     *
     * @return 是否成功
     */
    @PostMapping("/enable")
    public ApiResponse<Boolean> enable(
            @RequestParam(required = false) Long personnelFileId) {
        try {
            esignProfileService.setStatus(1, personnelFileId);
            return success(Boolean.TRUE, "签名已启用");
        } catch (Exception ex) {
            return exception(ex, "启用签名");
        }
    }

    /**
     * 停用签名
     *
     * 示例请求：
     * POST /api/esign/profile/disable
     *
     * @return 是否成功
     */
    @PostMapping("/disable")
    public ApiResponse<Boolean> disable(
            @RequestParam(required = false) Long personnelFileId) {
        try {
            esignProfileService.setStatus(0, personnelFileId);
            return success(Boolean.TRUE, "签名已停用");
        } catch (Exception ex) {
            return exception(ex, "停用签名");
        }
    }
    // endregion
}
