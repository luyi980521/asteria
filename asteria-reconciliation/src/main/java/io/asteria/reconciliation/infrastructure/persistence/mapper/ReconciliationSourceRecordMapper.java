package io.asteria.reconciliation.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.asteria.reconciliation.infrastructure.persistence.dataobject.ReconciliationSourceRecordDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * reconciliation_source_record 的 MyBatis-Plus 映射；自定义 SQL 位于同名 XML。
 */
@Mapper
public interface ReconciliationSourceRecordMapper extends BaseMapper<ReconciliationSourceRecordDO> {
    /**
     * 仅忽略来源三元组冲突，不覆盖已存在的证据。
     */
    int insertAllIfAbsent(@Param("records") java.util.List<ReconciliationSourceRecordDO> records);
    /**
     * 按主键读取单行，避免加载关联记录集合。
     */
    ReconciliationSourceRecordDO findById(@Param("id") Long id);

    /**
     * 按来源幂等键读取不可变快照。
     */
    ReconciliationSourceRecordDO findBySource(@Param("sourceType") String sourceType, @Param("sourceRecordId") String sourceRecordId, @Param("sourceVersion") Long sourceVersion);

    /**
     * 按记录 ID 升序分页查询业务窗口内发生且在截止时间前或当时已创建的快照。
     *
     * @param windowStart 业务窗口起点（含）
     * @param windowEnd 业务窗口终点（不含）
     * @param sourceCutoffAt 快照创建时间上限（含）
     * @param afterId 上一页最后一条记录的 ID（不含），首页传 0
     * @param limit 每页记录数，范围为 1 至 1000
     * @return 当前页的来源快照，无匹配时返回空列表
     */
    List<ReconciliationSourceRecordDO> findByWindowAndSourceCutoff(
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd,
            @Param("sourceCutoffAt") Instant sourceCutoffAt,
            @Param("afterId") long afterId,
            @Param("limit") int limit);

    /**
     * 按业务键升序分页，保留仅在一侧出现的键。
     *
     * @param leftSourceType 左侧来源
     * @param rightSourceType 右侧来源
     * @param windowStart 业务窗口起点（含）
     * @param windowEnd 业务窗口终点（不含）
     * @param sourceCutoffAt 快照创建时间上限（含）
     * @param afterBusinessKey 上一页末尾业务键（不含），首页传 null 或空字符串
     * @param limit 每页键数，范围为 1 至 1000
     * @return 去重后的当前页业务键
     */
    List<String> findDistinctBusinessKeys(
            @Param("leftSourceType") String leftSourceType,
            @Param("rightSourceType") String rightSourceType,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd,
            @Param("sourceCutoffAt") Instant sourceCutoffAt,
            @Param("afterBusinessKey") String afterBusinessKey,
            @Param("limit") int limit);

    /**
     * 批量读取两侧业务键对应的所有版本，不限制记录数。
     *
     * @param businessKeys 待查询的业务键集合
     * @param leftSourceType 左侧来源
     * @param rightSourceType 右侧来源
     * @param windowStart 业务窗口起点（含）
     * @param windowEnd 业务窗口终点（不含）
     * @param sourceCutoffAt 快照创建时间上限（含）
     * @return 符合条件的来源快照，键集合为空时返回空列表
     */
    List<ReconciliationSourceRecordDO> findByBusinessKeys(
            @Param("businessKeys") Collection<String> businessKeys,
            @Param("leftSourceType") String leftSourceType,
            @Param("rightSourceType") String rightSourceType,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd,
            @Param("sourceCutoffAt") Instant sourceCutoffAt);
}
