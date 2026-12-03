package com.tonghui.erp.Common.Dto.Doc;

import com.tonghui.erp.Data.Entity.DocRecord;
import com.tonghui.erp.Data.Entity.DocTemplate;
import com.tonghui.erp.Data.Entity.DocTemplateVersion;
import com.tonghui.erp.Data.Entity.EsignRecord;
import lombok.Data;

import java.util.List;

/**
 * 电子签名 / Word 记录模板相关 DTO 集合
 * <p>
 * 使用静态内部类集中定义，避免为每个小结构单独建文件。
 * </p>
 */
public class DocDtos {

    // region 页面设置
    // ===================================
    // 页面设置
    // ===================================

    /**
     * 页边距（twips）
     */
    @Data
    public static class Margin {
        private Integer top;
        private Integer right;
        private Integer bottom;
        private Integer left;
    }

    /**
     * 纸张大小/方向/页边距
     */
    @Data
    public static class Page {
        private Integer w;
        private Integer h;
        private String orient;
        private Margin margin;
    }
    // endregion

    // region 模板配置
    // ===================================
    // 模板配置
    // ===================================

    /**
     * 签名角色
     */
    @Data
    public static class Role {
        private String key;
        private String name;
    }

    /**
     * 锁定项
     */
    @Data
    public static class Lock {
        private String id;
        private String name;
        private List<String> elements;
    }

    /**
     * 签名位
     */
    @Data
    public static class Slot {
        private String id;
        private String elId;
        private String role;
        private String lockId;
        private String meaning;
    }

    /**
     * 模板配置（角色/签名位/锁定项）
     */
    @Data
    public static class Config {
        private List<Role> roles;
        private List<Lock> locks;
        private List<Slot> slots;
    }
    // endregion

    // region 解析与模板
    // ===================================
    // 解析与模板
    // ===================================

    /**
     * docx 解析结果
     */
    @Data
    public static class ParseResult {
        private Long fileId;
        private String html;
        private Page page;
        private Integer elementCount;
        private List<String> warnings;
    }

    /**
     * 模板保存请求
     */
    @Data
    public static class TemplateSave {
        private Long sourceFileId;
        private String code;
        private String name;
        private String category;
        private String remark;
        private String html;
        private String configJson;
        private String pageJson;
    }

    /**
     * 模板详情
     */
    @Data
    public static class TemplateDetail {
        private DocTemplate template;
        private DocTemplateVersion version;
    }
    // endregion

    // region 记录与签署
    // ===================================
    // 记录与签署
    // ===================================

    /**
     * 创建记录请求
     */
    @Data
    public static class RecordCreate {
        private Long templateId;
        private String title;
        private String bizType;
        private Long bizId;
    }

    /**
     * 记录详情
     */
    @Data
    public static class RecordDetail {
        private DocRecord record;
        private Config config;
        private Page page;
        private List<EsignRecord> signatures;
    }

    /**
     * 保存记录 HTML 请求
     */
    @Data
    public static class HtmlSave {
        private String html;
    }

    /**
     * 签署请求
     */
    @Data
    public static class SignRequest {
        private String slotId;
        private String password;
        /**
         * 验证版使用：指定签署人；正式版忽略，强制取当前登录人
         */
        private Long signerPersonnelId;
    }

    /**
     * 签署结果
     */
    @Data
    public static class SignResult {
        private String signNo;
        private String status;
        private String html;
        private List<String> locked;
    }

    /**
     * 验签结果
     */
    @Data
    public static class VerifyResult {
        private Boolean valid;
        private List<String> errors;
    }

    /**
     * 签名档案
     */
    @Data
    public static class Profile {
        private Long profileId;
        private Long personnelFileId;
        private String personnelName;
        private String employeeNo;
        private Long signImageFileId;
        private String imageUrl;
        private Integer status;
        private Integer imageWidth;
        private Integer imageHeight;
    }
    // endregion
}
