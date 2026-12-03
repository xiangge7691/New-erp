package com.tonghui.erp.Controller;

import com.tonghui.erp.Common.Dto.ApiResponse;
import com.tonghui.erp.Common.Dto.PageRequestDto;
import com.tonghui.erp.Common.Dto.PagedResult;
import com.tonghui.erp.Data.Entity.FileInfo;
import com.tonghui.erp.Service.BusinessFileService;
import com.tonghui.erp.Service.FileInfoService;
import com.tonghui.erp.Service.FileOperationLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * 文件管理控制器
 *
 * 接口清单：
 * ┌────┬──────────────────────────┬────────┬─────────────────────────────────────┐
 * │ #  │ 接口                     │ 方法   │ 说明                                │
 * ├────┼──────────────────────────┼────────┼─────────────────────────────────────┤
 * │ 1  │ /api/files/upload-business│ POST  │ 【推荐】按业务路径上传（主要方式）   │
 * │ 2  │ /api/files/upload         │ POST  │ 通用上传（旧版兼容，按文件类型分目录）│
 * │ 3  │ /api/files/{id}           │ GET   │ 下载文件                            │
 * │ 4  │ /api/files/info/{id}      │ GET   │ 获取文件元数据                      │
 * │ 5  │ /api/files/{id}           │ DELETE│ 删除文件（磁盘+数据库）             │
 * │ 6  │ /api/files/business       │ GET   │ 按业务ID+类型查询文件列表           │
 * │ 7  │ /api/files/list           │ GET   │ 按分类分页查询（辅助，较少使用）     │
 * └────┴──────────────────────────┴────────┴─────────────────────────────────────┘
 *
 * 业务类型枚举（businessType）：
 * 命名规范：{父类型}_{子类型}，目录结构：{顶级目录}/{子目录}
 *
 * 设备管理（EQUIPMENT）：
 * - EQUIPMENT_MAINTENANCE    → 设备管理/维保
 * - EQUIPMENT_PHOTO          → 设备管理/照片
 * - EQUIPMENT_DOCUMENT       → 设备管理/文档
 * - EQUIPMENT_REPORT         → 设备管理/报告
 * - EQUIPMENT_CERTIFICATE    → 设备管理/证书
 *
 * 生产管理（PRODUCTION）：
 * - PRODUCTION_PLAN          → 生产管理/计划
 * - PRODUCTION_RECORD        → 生产管理/记录
 * - PRODUCTION_PROCESS       → 生产管理/工序
 * - PRODUCTION_REPORT        → 生产管理/报告
 * - PRODUCTION_PHOTO         → 生产管理/照片
 *
 * 制剂管理（PREPARATION）：
 * - PREPARATION_DOCUMENT     → 制剂管理/文档
 * - PREPARATION_FORMULA      → 制剂管理/配方
 * - PREPARATION_SPEC         → 制剂管理/规格
 * - PREPARATION_RECORD       → 制剂管理/记录
 * - PREPARATION_PROCESS_CHART → 制剂管理/工艺规程流程图
 *
 * 物料管理（MATERIAL）：
 * - MATERIAL_FILE            → 物料管理/文件
 * - MATERIAL_CERTIFICATE     → 物料管理/证书
 * - MATERIAL_PHOTO           → 物料管理/照片
 *
 * 库存管理（STOCK）：
 * - STOCK_IN_PURCHASE        → 库存管理/入库单/原料
 * - STOCK_IN_AUXILIARY       → 库存管理/入库单/辅料
 * - STOCK_IN_PACKAGING       → 库存管理/入库单/包材
 * - STOCK_IN_PRODUCT         → 库存管理/入库单/成品
 * - STOCK_OUT_SALES          → 库存管理/出库单/销售
 * - STOCK_OUT_PRODUCTION     → 库存管理/出库单/领料
 * - STOCK_OUT_RETURN         → 库存管理/出库单/退货
 *
 * 采购管理（PURCHASE）：
 * - PURCHASE_ORDER           → 采购管理/订单
 * - PURCHASE_CONTRACT        → 采购管理/合同
 * - PURCHASE_INVOICE         → 采购管理/发票
 * - PURCHASE_PHOTO           → 采购管理/照片
 *
 * 质量管理（QUALITY）：
 * - QUALITY_RECORD           → 质量管理/记录
 * - QUALITY_INSPECTION       → 质量管理/质检
 * - QUALITY_SAMPLING         → 质量管理/取样
 * - QUALITY_INSPECTION_RECORD → 质量管理/请检记录
 * - QUALITY_CERTIFICATE      → 质量管理/证书
 * - QUALITY_REPORT           → 质量管理/报告
 *
 * 人员管理（PERSONNEL）：
 * - PERSONNEL_CERTIFICATE    → 人员管理/证书
 * - PERSONNEL_ATTACHMENT     → 人员管理/附件
 * - PERSONNEL_PHOTO          → 人员管理/照片
 *
 * 机构管理（ORGANIZATION）：
 * - ORGANIZATION_LICENSE     → 机构管理/许可
 * - ORGANIZATION_POSITION    → 机构管理/岗位
 *
 * 车间环境（ROOM）：
 * - ROOM_CLEAN_INSPECTION    → 车间环境/洁净检测
 * - ROOM_CLEANING_RECORD     → 车间环境/清洁记录
 * - ROOM_TEMPERATURE_HUMIDITY → 车间环境/温湿度记录
 * - ROOM_PRESSURE_DIFFERENCE → 车间环境/压差记录
 * - ROOM_DISINFECTION        → 车间环境/消毒记录
 * - ROOM_PHOTO               → 车间环境/照片
 *
 * 环境管理（ENVIRONMENT）：
 * - ENVIRONMENT_LICENSE      → 环境管理/许可
 * - ENVIRONMENT_REPORT       → 环境管理/报告
 *
 * 审批管理（APPROVAL）：
 * - APPROVAL_DOCUMENT        → 审批管理/文档
 *
 * 供应商管理（SUPPLIER）：
 * - SUPPLIER_CERTIFICATE     → 供应商管理/证书
 * - SUPPLIER_PHOTO           → 供应商管理/照片
 *
 * 客户管理（CUSTOMER）：
 * - CUSTOMER_CERTIFICATE     → 客户管理/证书
 * - CUSTOMER_PHOTO           → 客户管理/照片
 *
 * 通用（GENERAL）：
 * - GENERAL                  → 通用文件
 */
@RestController
@RequestMapping("/api/files")
public class FileController extends BaseController {

    /**
     * 文件信息服务（上传、查询、删除文件元数据）
     */
    @Autowired
    private FileInfoService fileInfoService;

    /**
     * 文件操作日志服务
     */
    @Autowired
    private FileOperationLogService fileOperationLogService;

    /**
     * 业务附件服务（用于删除文件前检查业务引用）
     */
    @Autowired
    private BusinessFileService businessFileService;

    /**
     * 文件存储服务（覆盖内容时计算 MD5 等）
     */
    @Autowired
    private com.tonghui.erp.Service.FileStorageService fileStorageService;

    // region 按业务路径上传
    // ===================================
    // 按业务路径上传
    // ===================================

    /**
     * 按业务路径上传文件（推荐使用）
     *
     * 文件存储路径格式：{basePath}/{中文目录}/{年}/{月}/{实体名}/{uuid.ext}
     * 示例：uploaded-files/设备维保/2026/06/热风循环烘箱/a1b2c3d4.pdf
     *
     * @param file         文件对象（multipart/form-data，字段名 file）
     * @param businessType 业务类型（必填），见上方业务类型枚举
     * @param businessId   业务ID（必填），如维保记录ID、生产计划ID等
     * @param entityName   实体名称（选填），用于目录名，如设备名称。为空时默认"未命名"
     * @param description  文件描述（选填）
     * @return FileInfo 对象，包含 fileId、originalName、filePath、fileUrl 等
     *
     * 请求示例（Apifox）：
     * POST /api/files/upload-business
     * Content-Type: multipart/form-data
     * body:
     *   file:           [选择文件]
     *   businessType:   EQUIPMENT_MAINTENANCE
     *   businessId:     1
     *   entityName:     热风循环烘箱
     *   description:    维修单据
     *
     * 响应示例：
     * {
     *   "code": 200,
     *   "message": "文件上传成功",
     *   "data": {
     *     "fileId": 101,
     *     "originalName": "维修单.jpg",
     *     "storedName": "a1b2c3d4e5f6.jpg",
     *     "filePath": "uploaded-files/设备维保/2026/06/热风循环烘箱/a1b2c3d4e5f6.jpg",
     *     "fileSize": 204800,
     *     "contentType": "image/jpeg",
     *     "fileExtension": "jpg",
     *     "category": "设备维保",
     *     "description": "维修单据",
     *     "storageType": "LOCAL",
     *     "businessId": 1,
     *     "businessType": "EQUIPMENT_MAINTENANCE",
     *     "fileUrl": "/api/files/101"
     *   },
     *   "timestamp": 1719734400000
     * }
     *
     * @deprecated 新业务请使用 POST /api/business-files/upload（统一附件关系表）。
     *             本接口仅保留给未迁移页面，迁移完成后下线。
     */
    @Deprecated
    @PostMapping("/upload-business")
    public ApiResponse<FileInfo> uploadFileWithBusinessPath(
            @RequestParam("file") MultipartFile file,
            @RequestParam String businessType,
            @RequestParam Long businessId,
            @RequestParam(required = false) String entityName,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String customPath) {
        try {
            FileInfo fileInfo = fileInfoService.uploadFileWithBusinessPath(file, businessType, businessId, entityName, description, customPath);
            // 记录操作日志
            fileOperationLogService.log(fileInfo.getFileId(), fileInfo.getOriginalName(), fileInfo.getFilePath(), "UPLOAD", "business", null);
            return success(fileInfo, "文件上传成功");
        } catch (IOException e) {
            return exception(e, "文件上传");
        } catch (IllegalArgumentException e) {
            return error(e.getMessage());
        }
    }

    // endregion

    // region 通用上传
    // ===================================
    // 通用上传
    // ===================================

    /**
     * 通用文件上传（旧版接口，建议改用 /upload-business）
     *
     * 与 /upload-business 的区别：
     * - 存储路径按文件类型分目录：images / documents / archives
     * - 不创建业务路径目录结构
     * - 仍支持 businessId + businessType 参数关联业务
     *
     * @param file         文件对象（multipart/form-data，字段名 file）
     * @param category     文件分类（选填），如 image/document/archive，不填默认 documents
     * @param description  文件描述（选填）
     * @param businessId   业务ID（选填）
     * @param businessType 业务类型（选填）
     * @return FileInfo 对象
     *
     * 请求示例：
     * POST /api/files/upload
     * Content-Type: multipart/form-data
     * body:
     *   file:         [选择文件]
     *   category:     document
     *   description:  通用文档
     *
     * @deprecated 新业务请使用 POST /api/business-files/upload（统一附件关系表）。
     *             本接口仅保留给未迁移页面，迁移完成后下线。
     */
    @Deprecated
    @PostMapping("/upload")
    public ApiResponse<FileInfo> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "businessId", required = false) Long businessId,
            @RequestParam(value = "businessType", required = false) String businessType) {
        try {
            FileInfo fileInfo = fileInfoService.uploadFileWithBusiness(file, category, description, businessId, businessType);
            // 记录操作日志
            fileOperationLogService.log(fileInfo.getFileId(), fileInfo.getOriginalName(), fileInfo.getFilePath(), "UPLOAD", "business", null);
            return success(fileInfo, "文件上传成功");
        } catch (IOException e) {
            return exception(e, "文件上传");
        } catch (IllegalArgumentException e) {
            return error(e.getMessage());
        }
    }

    // endregion

    // region 下载文件
    // ===================================
    // 下载文件
    // ===================================

    /**
     * 下载文件
     *
     * 返回文件流，Content-Type 根据文件类型自动设置。
     * 前端可直接通过 window.open('/api/files/{fileId}') 或 <a> 标签下载。
     *
     * @param id 文件ID（路径参数）
     * @return 文件流（二进制），HTTP 响应头包含 Content-Disposition 触发下载
     *
     * 请求示例：
     * GET /api/files/101
     *
     * 响应：
     * HTTP/1.1 200 OK
     * Content-Type: image/jpeg
     * Content-Disposition: attachment; filename*=UTF-8''维修单.jpg
     * [二进制文件内容]
     */
    @GetMapping("/{id}")
    public ResponseEntity<Resource> downloadFile(@PathVariable Long id, HttpServletRequest request) {
        try {
            FileInfo fileInfo = fileInfoService.getById(id);
            if (fileInfo == null) {
                return ResponseEntity.notFound().build();
            }

            InputStream inputStream = fileInfoService.getFileInputStream(id);
            InputStreamResource resource = new InputStreamResource(inputStream);

            // 记录操作日志
            fileOperationLogService.log(fileInfo.getFileId(), fileInfo.getOriginalName(), fileInfo.getFilePath(), "DOWNLOAD", "business", null);

            String contentType = fileInfo.getContentType();
            if (contentType == null || !contentType.startsWith("image/")) {
                contentType = "application/octet-stream";
            }

            String filename = URLEncoder.encode(fileInfo.getOriginalName(), StandardCharsets.UTF_8);

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    // endregion

    // region 按ID预览文件
    // ===================================
    // 按ID预览文件
    // ===================================

    /**
     * 按文件ID预览文件（不计入操作日志）
     * <p>
     * 与下载接口的区别：Content-Disposition 为 inline（浏览器内直接显示），
     * 而非 attachment（触发下载）；不记录操作日志
     * </p>
     *
     * @param id 文件ID（路径参数）
     * @return 文件流（用于前端预览）
     *
     * 请求示例：
     * GET /api/files/preview/101
     *
     * 响应：
     * HTTP/1.1 200 OK
     * Content-Type: image/jpeg
     * Content-Disposition: inline; filename*=UTF-8''维修单.jpg
     * [二进制文件内容]
     */
    @GetMapping("/preview/{id}")
    public ResponseEntity<Resource> previewFile(@PathVariable Long id) {
        try {
            FileInfo fileInfo = fileInfoService.getById(id);
            if (fileInfo == null) {
                return ResponseEntity.notFound().build();
            }

            InputStream inputStream = fileInfoService.getFileInputStream(id);
            InputStreamResource resource = new InputStreamResource(inputStream);

            String contentType = fileInfo.getContentType();
            if (contentType == null || contentType.isBlank()) {
                contentType = "application/octet-stream";
            }

            String filename = URLEncoder.encode(fileInfo.getOriginalName(), StandardCharsets.UTF_8);

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + filename)
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    // endregion

    // region 获取文件元数据
    // ===================================
    // 获取文件元数据
    // ===================================

    /**
     * 获取文件元数据（不返回文件内容）
     *
     * 返回 FileInfo 对象，包含原始文件名、存储路径、大小、类型、业务关联信息等。
     * 用于前端展示文件列表、获取下载链接等场景。
     *
     * @param id 文件ID（路径参数）
     * @return FileInfo 对象
     *
     * 请求示例：
     * GET /api/files/info/101
     *
     * 响应示例：
     * {
     *   "code": 200,
     *   "message": "操作成功",
     *   "data": {
     *     "fileId": 101,
     *     "originalName": "维修单.jpg",
     *     "storedName": "a1b2c3d4e5f6.jpg",
     *     "filePath": "uploaded-files/维保记录/2026/06/热风循环烘箱/a1b2c3d4e5f6.jpg",
     *     "fileSize": 204800,
     *     "contentType": "image/jpeg",
     *     "fileExtension": "jpg",
     *     "fileMd5": "d41d8cd98f00b204e9800998ecf8427e",
     *     "category": "维保记录",
     *     "description": "维修单据",
     *     "storageType": "LOCAL",
     *     "businessId": 1,
     *     "businessType": "EQUIPMENT_MAINTENANCE",
     *     "createdBy": 1,
     *     "createdTime": "2026-06-30T10:00:00",
     *     "fileUrl": "/api/files/101"
     *   },
     *   "timestamp": 1719734400000
     * }
     */
    /**
     * 覆盖已有文件内容（保持 fileId 不变）
     * <p>用于 Word 在线编辑保存，避免每次保存生成新附件。</p>
     *
     * 示例请求：
     * PUT /api/files/883/content
     * Content-Type: multipart/form-data
     * file: 修改后的.docx
     *
     * @param id   文件ID
     * @param file 新文件内容
     * @return 更新后的文件信息
     */
    @PutMapping("/{id}/content")
    public ApiResponse<FileInfo> overwriteContent(@PathVariable Long id,
                                                  @RequestParam("file") MultipartFile file) {
        try {
            FileInfo info = fileInfoService.getById(id);
            if (info == null) {
                return ApiResponse.notFound("文件不存在：" + id);
            }
            if (file == null || file.isEmpty()) {
                return ApiResponse.badRequest("文件内容不能为空");
            }
            Path path = Path.of(info.getFilePath());
            Files.createDirectories(path.getParent());
            Files.copy(file.getInputStream(), path, StandardCopyOption.REPLACE_EXISTING);

            info.setFileSize(file.getSize());
            info.setContentType(file.getContentType());
            info.setFileMd5(fileStorageService.calculateMD5(file));
            fileInfoService.updateById(info);
            return success(info, "文件已更新");
        } catch (Exception ex) {
            return exception(ex, "覆盖文件内容");
        }
    }

    @GetMapping("/info/{id}")
    public ApiResponse<FileInfo> getFileInfo(@PathVariable Long id) {
        try {
            FileInfo fileInfo = fileInfoService.getById(id);
            if (fileInfo == null) {
                return error("文件不存在");
            }
            return success(fileInfo);
        } catch (Exception e) {
            return exception(e, "获取文件信息");
        }
    }

    // endregion

    // region 删除文件
    // ===================================
    // 删除文件
    // ===================================

    /**
     * 删除文件（同时删除磁盘文件和数据库记录）
     *
     * 注意：此操作不可逆。如果文件被业务关联（如维保附件），
     * 应先通过业务接口（如 DELETE /api/equipmentMaintenance/{id}/attachments/{fileId}）删除。
     *
     * @param id 文件ID（路径参数）
     * @return 是否删除成功
     *
     * 请求示例：
     * DELETE /api/files/101
     *
     * 响应示例：
     * {
     *   "code": 200,
     *   "message": "文件删除成功",
     *   "data": true,
     *   "timestamp": 1719734400000
     * }
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Boolean> deleteFile(@PathVariable Long id) {
        try {
            // 业务附件关系表存在引用时禁止直接删除文件，避免业务附件悬空
            long refs = businessFileService.countByFileId(id);
            if (refs > 0) {
                return error("该文件已被 " + refs + " 条业务记录引用，请从业务页面删除附件");
            }
            // 先获取文件信息，用于记录操作日志
            FileInfo fileInfo = fileInfoService.getById(id);
            boolean result = fileInfoService.deleteFile(id);
            // 记录操作日志
            if (result && fileInfo != null) {
                fileOperationLogService.log(id, fileInfo.getOriginalName(), fileInfo.getFilePath(), "DELETE", "business", null);
            }
            return success(result, result ? "文件删除成功" : "文件删除失败");
        } catch (Exception e) {
            return exception(e, "文件删除");
        }
    }

    // endregion

    // region 按业务查询文件
    // ===================================
    // 按业务查询文件
    // ===================================

    /**
     * 按业务ID和业务类型查询文件列表
     *
     * 用于查询某个业务记录关联的所有附件。
     * 如：查询维保记录ID=1的所有附件、查询生产计划ID=10的所有文件等。
     *
     * @param businessId   业务ID（必填），如维保记录ID
     * @param businessType 业务类型（必填），见上方业务类型枚举
     * @param customPath   自定义路径段（选填，精确匹配custom_path字段）
     * @return FileInfo 列表
     *
     * 请求示例：
     * GET /api/files/business?businessId=1&businessType=EQUIPMENT_MAINTENANCE
     *
     * 带自定义路径精确过滤示例：
     * GET /api/files/business?businessId=1&businessType=PREPARATION_PROCESS_CHART&customPath=固体制剂车间
     *
     * 响应示例：
     * {
     *   "code": 200,
     *   "message": "操作成功",
     *   "data": [
     *     {
     *       "fileId": 101,
     *       "originalName": "维修单.jpg",
     *       "fileSize": 204800,
     *       "contentType": "image/jpeg",
     *       "fileUrl": "/api/files/101"
     *     },
     *     {
     *       "fileId": 102,
     *       "originalName": "保养记录.pdf",
     *       "fileSize": 102400,
     *       "contentType": "application/pdf",
     *       "fileUrl": "/api/files/102"
     *     }
     *   ],
     *   "timestamp": 1719734400000
     * }
     *
     * @deprecated 新业务请使用 GET /api/business-files（统一附件关系表）。
     *             本接口仅保留给未迁移页面，迁移完成后下线。
     */
    @Deprecated
    @GetMapping("/business")
    public ApiResponse<List<FileInfo>> getFilesByBusiness(
            @RequestParam Long businessId,
            @RequestParam String businessType,
            @RequestParam(required = false) String customPath) {
        try {
            List<FileInfo> files = fileInfoService.getFilesByBusiness(businessId, businessType, customPath);
            return success(files);
        } catch (Exception e) {
            return exception(e, "查询业务相关文件");
        }
    }

    // endregion

    // region 按分类分页查询
    // ===================================
    // 按分类分页查询
    // ===================================

    /**
     * 按文件分类分页查询文件列表（辅助接口）
     *
     * 通常不需要直接调用此接口，建议使用 /business 按业务查询。
     * 此接口适用于管理员查看所有图片、所有文档等场景。
     *
     * @param category    文件分类（选填），如 image/document/archive，不填查询全部
     * @param pageIndex   页码，从0开始（必填）
     * @param pageSize    每页大小（必填）
     * @return 分页结果
     *
     * 请求示例：
     * GET /api/files/list?category=image&pageIndex=0&pageSize=20
     */
    @GetMapping("/list")
    public ApiResponse<PagedResult<FileInfo>> listFiles(
            @RequestParam(value = "category", required = false) String category,
            @ModelAttribute PageRequestDto pageRequest) {
        try {
            pageRequest = processPageRequest(pageRequest);
            PagedResult<FileInfo> result = fileInfoService.getFilesByCategory(
                category, pageRequest.getPageIndex(), pageRequest.getPageSize());
            return success(result);
        } catch (Exception e) {
            return exception(e, "查询文件列表");
        }
    }

    // endregion
}
