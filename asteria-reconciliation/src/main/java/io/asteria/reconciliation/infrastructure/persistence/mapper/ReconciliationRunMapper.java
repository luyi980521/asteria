package io.asteria.reconciliation.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.asteria.reconciliation.infrastructure.persistence.dataobject.ReconciliationRunDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * reconciliation_run 的 MyBatis-Plus 映射；自定义 SQL 位于同名 XML。
 */
@Mapper
public interface ReconciliationRunMapper extends BaseMapper<ReconciliationRunDO> {
    /**
     * 按主键读取单行，避免加载关联记录集合。
     */
    ReconciliationRunDO findById(@Param("id") Long id);

    /**
     * 仅修改可变字段，WHERE 校验旧版本，返回实际更新行数。
     */
    int updateWithVersion(ReconciliationRunDO dataObject);

    /**
     * 同时匹配原状态和版本，更新运行时间及状态并递增版本。
     *
     * @param runId 对账运行主键
     * @param expectedStatus 期望的原状态
     * @param targetStatus 目标状态
     * @param version 当前版本号
     * @param failureReason 运行失败原因，其他状态为空
     * @return 实际更新行数
     */
    int updateStatusWithVersion(@Param("runId") Long runId,
                                @Param("expectedStatus") String expectedStatus,
                                @Param("targetStatus") String targetStatus,
                                @Param("version") Long version,
                                @Param("failureReason") String failureReason);

    /**
     * 按主键、期望状态和当前版本写入完成时间及全部分类计数。
     *
     * @param row 包含主键、完成时间及统计数据的运行快照
     * @param expectedStatus 期望的原状态
     * @param targetStatus 目标状态
     * @param version 当前数据库版本
     * @return 实际更新行数
     */
    int updateSummaryWithVersion(@Param("row") ReconciliationRunDO row,
                                 @Param("expectedStatus") String expectedStatus,
                                 @Param("targetStatus") String targetStatus,
                                 @Param("version") Long version);
}
