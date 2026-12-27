package io.asteria.reconciliation.domain.repository;

import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;
import io.asteria.reconciliation.domain.enums.ReconciliationSourceType;
import io.asteria.reconciliation.domain.valueobject.ReconciliationSourceRecordId;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.List;

/**
 * ReconciliationSourceRecord 持久化端口；仅追加，禁止覆盖历史快照。
 */
public interface ReconciliationSourceRecordRepository {
    /**
     * 按类型化主键读取，不存在时返回空值。
     */
    Optional<ReconciliationSourceRecord> findById(ReconciliationSourceRecordId id);

    /**
     * 按来源幂等键读取不可变快照。
     */
    Optional<ReconciliationSourceRecord> findBySource(ReconciliationSourceType sourceType, String sourceRecordId, Long sourceVersion);

    /**
     * 按记录 ID 升序分页查询业务窗口内发生且在截止时间前或当时已创建的快照。
     *
     * @param windowStart 业务窗口起点（含）
     * @param windowEnd 业务窗口终点（不含）
     * @param sourceCutoffAt 快照创建时间上限（含）
     * @param afterId 上一页最后一条记录的 ID（不含），首页传 0
     * @param limit 每页记录数，范围为 1 至 1000
     * @return 当前页的来源快照，无匹配时返回空列表
     * @throws IllegalArgumentException 游标为负数或每页记录数超出范围
     */
    List<ReconciliationSourceRecord> findByWindowAndSourceCutoff(
            Instant windowStart, Instant windowEnd, Instant sourceCutoffAt, long afterId, int limit);

    /**
     * 插入新记录；来源幂等键冲突应读取已有快照，不覆盖原始数据。
     */
    void save(ReconciliationSourceRecord domain);

    /**
     * 按来源三元组原子插入；已存在返回 false，主键等其他冲突仍抛持久化异常。
     */
    boolean saveIfAbsent(ReconciliationSourceRecord domain);

    /**
     * 分块批量插入并忽略已存在的来源三元组，返回新增行数；事务边界由调用方管理。
     */
    int saveAllIfAbsent(List<ReconciliationSourceRecord> records);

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
     * @throws IllegalArgumentException 每页键数超出范围
     */
    List<String> findDistinctBusinessKeys(
            ReconciliationSourceType leftSourceType,
            ReconciliationSourceType rightSourceType,
            Instant windowStart,
            Instant windowEnd,
            Instant sourceCutoffAt,
            String afterBusinessKey,
            int limit);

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
    List<ReconciliationSourceRecord> findByBusinessKeys(
            Collection<String> businessKeys,
            ReconciliationSourceType leftSourceType,
            ReconciliationSourceType rightSourceType,
            Instant windowStart,
            Instant windowEnd,
            Instant sourceCutoffAt);
}
