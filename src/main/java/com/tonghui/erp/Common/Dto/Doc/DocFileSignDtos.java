package com.tonghui.erp.Common.Dto.Doc;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * docx 签名位配置相关 DTO
 * <p>
 * 用于签名位与锁定区绑定的查询与保存，以及签名位已签状态返回。
 * </p>
 */
public class DocFileSignDtos {

    /**
     * 签名位配置与签署状态
     */
    @Data
    public static class SignSlotDto {

        /**
         * 签名位书签名，如 SIGN_R1_xxx
         */
        private String slotName;

        /**
         * 角色编码：R1检查人/R2复核人
         */
        private String roleCode;

        /**
         * 签名位展示名称（检查人/复核人）
         */
        private String meaning;

        /**
         * 绑定锁定区内容控件tag，如 LOCK_1；
         * NONE=不锁定，AUTO/空=自动识别所在内容控件
         */
        private String lockTag;

        /**
         * 排序号
         */
        private Integer sortNo;

        /**
         * 是否已签署
         */
        private Boolean signed;

        /**
         * 签署人姓名
         */
        private String signerName;

        /**
         * 签署时间
         */
        private LocalDateTime signedTime;

        /**
         * 签名流水号
         */
        private String signNo;
    }

    /**
     * 保存签名位绑定请求
     */
    @Data
    public static class SaveSlotsRequest {

        /**
         * 签名位列表（整体覆盖保存）
         */
        private List<SignSlotDto> slots;
    }
}
