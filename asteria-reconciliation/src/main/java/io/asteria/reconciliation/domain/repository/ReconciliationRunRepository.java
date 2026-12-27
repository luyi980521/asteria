package io.asteria.reconciliation.domain.repository;

import io.asteria.reconciliation.domain.entity.ReconciliationRun;
import io.asteria.reconciliation.domain.enums.ReconciliationRunStatus;
import io.asteria.reconciliation.domain.valueobject.ReconciliationRunId;

import java.util.Optional;

/**
 * ReconciliationRun 持久化端口；条件更新遵循现有版本锁约定。
 */
public interface ReconciliationRunRepository {
    /**
     * 按类型化主键读取，不存在时返回空值。
     */
    Optional<ReconciliationRun> findById(ReconciliationRunId id);

    /**
     * 插入新记录；主键冲突由数据库拒绝。
     */
    void save(ReconciliationRun domain);

    /**
     * 按原版本条件更新并在数据库递增；失败抛领域并发异常，成功后重新读取再进行下次更新。
     */
    void update(ReconciliationRun domain);

    /**
     * 原子保存运行的完成时间和分类计数，同时校验原状态和数据库版本。
     *
     * @param run 已完成的运行快照
     * @param expectedStatus 期望的数据库状态
     * @param targetStatus 与快照一致的目标状态
     * @param version 当前数据库版本，成功后递增一次
     * @return 更新一行时返回 true，状态或版本不匹配时返回 false
     */
    boolean updateStatusWithVersion(ReconciliationRun run, ReconciliationRunStatus expectedStatus,
                                    ReconciliationRunStatus targetStatus, Long version);

    /**
     * 按期望状态和当前版本原子更新运行状态，成功后版本加一，不修改统计数据。
     *
     * @param runId 对账运行标识
     * @param expectedStatus 期望的原状态
     * @param targetStatus 目标状态
     * @param version 当前版本号
     * @return 更新一行时返回 true，记录不存在或条件不匹配时返回 false
     * @throws IllegalArgumentException 目标为失败状态时须使用带失败原因的重载
     */
    default boolean updateStatusWithVersion(ReconciliationRunId runId, ReconciliationRunStatus expectedStatus,
                                            ReconciliationRunStatus targetStatus, Long version) {
        return updateStatusWithVersion(runId, expectedStatus, targetStatus, version, null);
    }

    /**
     * 按期望状态和当前版本原子更新状态及生命周期时间，成功后版本加一。
     *
     * @param runId 对账运行标识
     * @param expectedStatus 期望的原状态
     * @param targetStatus 目标状态
     * @param version 当前版本号
     * @param failureReason 失败时必填，其他状态传 null
     * @return 更新一行时返回 true，记录不存在或条件不匹配时返回 false
     * @throws IllegalArgumentException 失败原因与目标状态不匹配
     */
    boolean updateStatusWithVersion(ReconciliationRunId runId, ReconciliationRunStatus expectedStatus,
                                    ReconciliationRunStatus targetStatus, Long version, String failureReason);
}
