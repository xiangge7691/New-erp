package com.tonghui.erp.Data.mapper;

import com.tonghui.erp.Data.Entity.VerificationRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;

/**
 * 验证记录数据访问Mapper接口
 */
@Mapper
public interface VerificationRecordMapper extends BaseMapper<VerificationRecord> {

    /**
     * 查询已到期及即将到期的验证计划（仅状态为「计划」，按执行日期判断）
     * <p>下次验证日期仅作记录展示，不参与首页待办与到期提醒。</p>
     *
     * @param warningDate 截止日期（今天 + 提前提醒天数）
     * @return 到期验证计划列表
     */
    @Select("SELECT * FROM verification_record " +
            "WHERE verification_status = '计划' " +
            "AND execute_date <= #{warningDate} " +
            "AND is_deleted = 0 " +
            "ORDER BY execute_date ASC")
    List<VerificationRecord> selectExpiringVerifications(@Param("warningDate") Date warningDate);

    /**
     * 根据验证编号物理删除已软删除的记录（释放唯一键约束）
     *
     * @param verificationNo 验证编号
     * @return 删除的记录数
     */
    @Delete("DELETE FROM verification_record WHERE verification_no = #{verificationNo} AND is_deleted = 1")
    int physicalDeleteByVerificationNo(@Param("verificationNo") String verificationNo);
}
