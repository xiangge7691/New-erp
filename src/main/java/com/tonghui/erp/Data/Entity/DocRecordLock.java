package com.tonghui.erp.Data.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 记录锁定快照表
 * <p>
 * 每次签署时记录被锁元素的 outerHTML 哈希；后续保存时逐元素比对，
 * 任一元素变化即拒绝保存（409）。
 * </p>
 *
 * @TableName doc_record_lock
 */
@TableName(value = "doc_record_lock")
@Data
public class DocRecordLock {

    // region 基本信息字段
    // ===================================
    // 基本信息字段
    // ===================================

    /**
     * 锁定ID
     */
    @TableId(value = "lock_id", type = IdType.AUTO)
    private Long lockId;

    /**
     * 记录ID
     */
    @TableField(value = "record_id")
    private Long recordId;

    /**
     * 锁定项ID：DOC 或模板锁定项ID
     */
    @TableField(value = "lock_key")
    private String lockKey;

    /**
     * JSON: {elId: sha256}
     */
    @TableField(value = "element_hashes")
    private String elementHashes;

    /**
     * 触发锁定的签名记录ID
     */
    @TableField(value = "locked_by")
    private Long lockedBy;

    /**
     * 锁定时间
     */
    @TableField(value = "locked_time")
    private LocalDateTime lockedTime;

    // endregion
}
