package io.asteria.reconciliation.application.service;

import io.asteria.reconciliation.domain.valueobject.ReconciliationRunId;

import java.time.Instant;

/**
 * 对账任务功能接口定义
 */
public interface ReconciliationRunApplicationService {

    /**
     * 执行对账任务，时间窗口为 [start, end)
     * @param ruleCode 对账规则代码
     * @param windowStart 开始时间
     * @param windowEnd 截止时间
     * @return 执行完成后的对账任务 ID
     */
    ReconciliationRunId executeReconciliation(String ruleCode, Instant windowStart, Instant windowEnd);
}
