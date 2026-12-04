package com.tonghui.erp.Data.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tonghui.erp.Data.Entity.DocFileSignSlot;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * docx 签名位与锁定区绑定 Mapper
 */
public interface DocFileSignSlotMapper extends BaseMapper<DocFileSignSlot> {

    /**
     * 物理删除某个文件的全部签名位绑定
     * <p>
     * 配置采用整体覆盖保存；使用原生 DELETE 绕过全局软删除拦截器，
     * 避免与唯一索引 uk_doc_file_sign_slot 冲突。
     * </p>
     *
     * @param fileId docx 文件ID
     * @return 删除行数
     */
    @Delete("DELETE FROM doc_file_sign_slot WHERE file_id = #{fileId}")
    int deleteByFileId(@Param("fileId") Long fileId);
}
