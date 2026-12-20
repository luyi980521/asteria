package io.asteria.reconciliation.application.service.impl;

import io.asteria.common.application.port.DistributedIdGenerator;
import io.asteria.common.domain.exception.BusinessException;
import io.asteria.reconciliation.application.service.ReconciliationRunApplicationService;
import io.asteria.reconciliation.domain.entity.ReconciliationDeliveryBatch;
import io.asteria.reconciliation.domain.entity.ReconciliationRule;
import io.asteria.reconciliation.domain.entity.ReconciliationRun;
import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;
import io.asteria.reconciliation.domain.enums.ReconciliationFileBatchStatus;
import io.asteria.reconciliation.domain.enums.ReconciliationRunStatus;
import io.asteria.reconciliation.domain.error.ReconciliationErrorCode;
import io.asteria.reconciliation.domain.repository.ReconciliationDeliveryBatchRepository;
import io.asteria.reconciliation.domain.repository.ReconciliationRuleRepository;
import io.asteria.reconciliation.domain.repository.ReconciliationRunRepository;
import io.asteria.reconciliation.domain.repository.ReconciliationSourceRecordRepository;
import io.asteria.reconciliation.domain.valueobject.ReconciliationRunId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 对账任务功能接口定义实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationRunApplicationServiceImpl implements ReconciliationRunApplicationService {

    private final ReconciliationRuleRepository reconciliationRuleRepository;

    private final ReconciliationDeliveryBatchRepository reconciliationDeliveryBatchRepository;

    private final ReconciliationSourceRecordRepository reconciliationSourceRecordRepository;

    private final ReconciliationRunRepository reconciliationRunRepository;

    private final DistributedIdGenerator distributedIdGenerator;

    /**
     * 执行对账任务，时间窗口为 [start, end)
     *
     * @param ruleCode    对账规则代码
     * @param windowStart 开始时间
     * @param windowEnd   截止时间
     * @return 执行完成后的对账任务 ID
     */
    @Override
    public ReconciliationRunId executeReconciliation(String ruleCode, Instant windowStart, Instant windowEnd) {

        // 查询对账规则
        Optional<ReconciliationRule> ruleOptional = reconciliationRuleRepository.findByRuleCode(ruleCode);
        if (ruleOptional.isEmpty()) {
            log.error("Reconciliation rule does not exist: {}", ruleCode);
            throw new BusinessException(ReconciliationErrorCode.INVALID_PARAMS);
        }
        ReconciliationRule rule = ruleOptional.get();

        // 校验规则有效性
        if (!rule.isEnabled()) {
            log.error("Reconciliation rule is not enabled: {}", ruleCode);
            throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
        }

        // 校验业务时间窗口
        validateReconciliationWindow(rule, windowStart, windowEnd);

        // 检查左右两侧来源数据是否完成导入
        ReconciliationDeliveryBatch leftDeliveryBatch = requireDeliveryBatch(
                rule.getLeftSourceType().name(), windowStart, windowEnd
        );
        ReconciliationDeliveryBatch rightDeliveryBatch = requireDeliveryBatch(
                rule.getRightSourceType().name(), windowStart, windowEnd
        );

        // 确定 sourceCutoffAt
        Instant sourceCutoffAt = Instant.now();

        // 创建 ReconciliationRun
        ReconciliationRun run = ReconciliationRun.create(
                ReconciliationRunId.of(distributedIdGenerator.nextId()),
                rule,
                windowStart,
                windowEnd,
                sourceCutoffAt,
                Instant.now()
        );
        reconciliationRunRepository.save(run);

        // 推进对账任务的状态
        run.start(Instant.now());
        boolean updated = reconciliationRunRepository.updateStatusWithVersion(
                run.getRunId(), ReconciliationRunStatus.CREATED, ReconciliationRunStatus.RUNNING, run.getVersion()
        );
        if (!updated) {
            log.warn("Update the run was ignored: {}", run.getRunId());
            throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
        }

        long afterId = 0L;
        int limit = 500;
        while (true) {
            /*
                核对操作实现方案与特点：
                1. 逐笔查询另一侧，实现简单，但存在 N+1 查询
                2. 左侧分页 + 右侧批量查询，容易用 Java 实现，需要补充反向漏单检查
                3. 按 businessKey 分页，再批量读取双方，保证同一匹配单元的数据一起处理
                4. PostgreSQL FULL OUTER JOIN，数据库集合运算，需要处理重复与版本问题
             */
            List<ReconciliationSourceRecord> sourceRecords = reconciliationSourceRecordRepository
                    .findByWindowAndSourceCutoff(windowStart, windowEnd, sourceCutoffAt, afterId, limit);
            if (CollectionUtils.isEmpty(sourceRecords)) {
                break;
            }



            afterId = sourceRecords.getLast().getRecordId().value();
        }


        // 7. 保存规则快照及运行记录

        // 8. 原子推进 CREATED → RUNNING

        // 9. 执行 Matching（下一阶段）

        // 10. 汇总结果并完成 Run（下一阶段）
        return null;
    }

    private void validateReconciliationWindow(ReconciliationRule rule, Instant windowStart, Instant windowEnd) {

        if (windowStart == null || windowEnd == null
                || rule.getGracePeriodSeconds() == null || rule.getGracePeriodSeconds() < 0) {
            log.error("Arguments are invalid: {}, {}, {}", windowStart, windowEnd, rule.getGracePeriodSeconds());
            throw new BusinessException(ReconciliationErrorCode.INVALID_PARAMS);
        }

        if (!windowStart.isBefore(windowEnd)) {
            log.error("The end time is earlier than the start time: {}, {}", windowEnd, windowStart);
            throw new BusinessException(ReconciliationErrorCode.INVALID_PARAMS);
        }

        // 校验时间窗口是否相差 1 个自然日
        Instant dayStart = windowStart.truncatedTo(ChronoUnit.DAYS);
        if (!dayStart.equals(windowStart) || !dayStart.plus(1, ChronoUnit.DAYS).equals(windowEnd)) {
            log.error("The start time or the end time is invalid: {}, {}, {}", windowStart, windowEnd, dayStart);
            throw new BusinessException(ReconciliationErrorCode.INVALID_PARAMS);
        }

        Instant earliestRunAt = windowEnd.plusSeconds(rule.getGracePeriodSeconds());
        Instant now = Instant.now();

        if (now.isBefore(earliestRunAt)) {
            log.error("The reconciliation window not ready: {}, {}", now, earliestRunAt);
            throw new BusinessException(ReconciliationErrorCode.INVALID_PARAMS);
        }

        log.info("The window start and window end validation passed");
    }

    private ReconciliationDeliveryBatch requireDeliveryBatch(String sourceSystem, Instant windowStart, Instant windowEnd) {

        // 为了支持重复导入，这里选版本号最高的当做有效文件
        ReconciliationDeliveryBatch deliveryBatch = reconciliationDeliveryBatchRepository.findBySourceAndWindow(
                        sourceSystem, windowStart, windowEnd)
                .stream()
                .max(Comparator.comparing(ReconciliationDeliveryBatch::getSchemaVersion))
                .orElseThrow(() -> {
                    log.error("No matching the delivery batch: {}, {}, {}", sourceSystem, windowStart, windowEnd);
                    return new BusinessException("No matching the delivery batch");
                });
        if (deliveryBatch.getStatus() != ReconciliationFileBatchStatus.IMPORTED) {
            log.error("The status of the delivery batch is invalid: {}, {}",
                    deliveryBatch.getBatchId().value(), deliveryBatch.getStatus());
            throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
        }
        return deliveryBatch;
    }
}
