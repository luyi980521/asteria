package io.asteria.reconciliation.application.service.impl;

import io.asteria.common.application.port.DistributedIdGenerator;
import io.asteria.common.domain.exception.BusinessException;
import io.asteria.common.domain.valueobject.Money;
import io.asteria.common.util.JsonUtils;
import io.asteria.reconciliation.application.service.ReconciliationRunApplicationService;
import io.asteria.reconciliation.domain.entity.*;
import io.asteria.reconciliation.domain.enums.ReconciliationDifferenceType;
import io.asteria.reconciliation.domain.enums.ReconciliationFileBatchStatus;
import io.asteria.reconciliation.domain.enums.ReconciliationMatchStatus;
import io.asteria.reconciliation.domain.enums.ReconciliationRunStatus;
import io.asteria.reconciliation.domain.error.ReconciliationErrorCode;
import io.asteria.reconciliation.domain.repository.*;
import io.asteria.reconciliation.domain.valueobject.ReconciliationMatchResultId;
import io.asteria.reconciliation.domain.valueobject.ReconciliationRunId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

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

    private final ReconciliationMatchResultRepository reconciliationMatchResultRepository;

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

        int limit = 500;
        String afterBusinessKey = null;
        long matchedCount = 0L;
        long mismatchedCount = 0L;
        long missingCount = 0L;
        long pendingCount = 0L;
        long duplicatedCount = 0L;
        while (true) {
            /*
                核对操作实现方案与特点：
                1. 逐笔查询另一侧，实现简单，但存在 N+1 查询
                2. 左侧分页 + 右侧批量查询，容易用 Java 实现，需要补充反向漏单检查
                3. 按 businessKey 分页，再批量读取双方，保证同一匹配单元的数据一起处理
                4. PostgreSQL FULL OUTER JOIN，数据库集合运算，需要处理重复与版本问题
             */
            // 本次使用方案 3
            List<String> businessKeys = reconciliationSourceRecordRepository.findDistinctBusinessKeys(
                    rule.getLeftSourceType(), rule.getRightSourceType(),
                    windowStart, windowEnd, sourceCutoffAt, afterBusinessKey, limit
            );
            if (CollectionUtils.isEmpty(businessKeys)) {
                break;
            }

            List<ReconciliationSourceRecord> sourceRecords = reconciliationSourceRecordRepository.findByBusinessKeys(
                    businessKeys, rule.getLeftSourceType(), rule.getRightSourceType(),
                    windowStart, windowEnd, sourceCutoffAt
            );
            if (CollectionUtils.isEmpty(sourceRecords)) {
                log.error("Failed to query the source record for records with the business key: {}",
                        JsonUtils.toJson(businessKeys));
                throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
            }

            // TODO 不能单纯按照 businessKey 取最高版本，否则可能把真实的重复记账凭证给过滤掉
            Map<String, List<ReconciliationSourceRecord>> businessSourceRecordMap = sourceRecords.stream()
                    .collect(Collectors.groupingBy(ReconciliationSourceRecord::getBusinessKey));
            for (String businessKey : businessKeys) {
                List<ReconciliationSourceRecord> sourceRecordSubList = businessSourceRecordMap
                        .getOrDefault(businessKey, Collections.emptyList());
                ReconciliationMatchResult matchResult = matchPaymentAndLedger(run, rule, businessKey, sourceRecordSubList);
                // TODO V2 版本改为批量存储
                reconciliationMatchResultRepository.save(matchResult);

                switch (matchResult.getStatus()) {
                    case MATCHED -> matchedCount++;
                    case MISMATCHED -> mismatchedCount++;
                    case MISSING -> missingCount++;
                    case PENDING -> pendingCount++;
                    case DUPLICATED -> duplicatedCount++;
                    default -> throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
                }
            }
            afterBusinessKey = businessKeys.getLast();
        }

        long totalCount = matchedCount
                + mismatchedCount
                + missingCount
                + pendingCount
                + duplicatedCount;

        // 推进任务状态为最终态
        run.complete(
                totalCount, matchedCount, mismatchedCount,
                missingCount, pendingCount, duplicatedCount, Instant.now()
        );
        updated = reconciliationRunRepository.updateStatusWithVersion(
                run,
                ReconciliationRunStatus.RUNNING,
                ReconciliationRunStatus.COMPLETED,
                run.getVersion()
        );
        if (!updated) {
            log.error("Failed to update the status of the reconciliation run to COMPLETE: {}, {}",
                    run.getRunId(), run.getVersion());
            throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
        }
        return run.getRunId();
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
                .max(Comparator.comparing(ReconciliationDeliveryBatch::getFileVersion))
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

    /**
     * 对账匹配规则
     */
    private ReconciliationMatchResult matchPaymentAndLedger(ReconciliationRun run,
                                                            ReconciliationRule rule,
                                                            String businessKey,
                                                            List<ReconciliationSourceRecord> sourceRecords) {

        List<Long> sourceRecordIds = sourceRecords.stream()
                .map(sr -> sr.getRecordId().value())
                .toList();
        // 分离左右两侧来源记录
        List<ReconciliationSourceRecord> leftSourceRecords = sourceRecords.stream()
                .filter(sr -> rule.getLeftSourceType() == sr.getSourceType())
                .toList();
        List<ReconciliationSourceRecord> rightSourceRecords = sourceRecords.stream()
                .filter(sr -> rule.getRightSourceType() == sr.getSourceType())
                .toList();

        // 检查左右两侧记录是否缺失
        if (CollectionUtils.isEmpty(leftSourceRecords) && CollectionUtils.isEmpty(rightSourceRecords)) {
            log.error("No source records found for business key: {}", businessKey);
            throw new BusinessException(ReconciliationErrorCode.INVALID_STATE);
        }

        ReconciliationSourceRecord leftSourceRecord = leftSourceRecords.stream().findFirst().orElse(null);
        ReconciliationSourceRecord rightSourceRecord = rightSourceRecords.stream().findFirst().orElse(null);
        int leftCount = leftSourceRecords.size();
        int rightCount = rightSourceRecords.size();
        Money leftAmount = leftCount == 1
                ? leftSourceRecords.getFirst().getAmount()
                : null;
        Money rightAmount = rightCount == 1
                ? rightSourceRecords.getFirst().getAmount()
                : null;

        if (leftSourceRecord == null && rightSourceRecord != null) {
            log.warn("The source record on the left was missing: {}", businessKey);
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .leftCount(leftCount)
                    .rightCount(rightCount)
                    .actualRightStatus(rightSourceRecord.getSourceStatus())
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISSING,
                    ReconciliationDifferenceType.MISSING_PAYMENT,
                    null, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }
        if (rightSourceRecord == null && leftSourceRecord != null) {
            log.warn("The source record on the right was missing: {}", businessKey);
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .leftCount(leftCount)
                    .rightCount(rightCount)
                    .actualLeftStatus(leftSourceRecord.getSourceStatus())
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISSING,
                    ReconciliationDifferenceType.MISSING_LEDGER,
                    leftAmount, null,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }

        // 检查记录数量及分录完整性
        if (leftSourceRecords.size() > 1) {
            log.warn("The number of the source record on the left was incorrect: {}", leftSourceRecords.size());
            List<Long> leftRecordIds = leftSourceRecords.stream()
                    .map(sr -> sr.getRecordId().value())
                    .toList();
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .leftCount(leftCount)
                    .rightCount(rightCount)
                    .duplicateSourceRecordIds(leftRecordIds)
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.DUPLICATE_RECORD,
                    null, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }
        if (rightSourceRecords.size() > 1) {
            log.warn("The number of the source record on the right was incorrect: {}", rightSourceRecords.size());
            List<Long> rightRecordIds = rightSourceRecords.stream()
                    .map(sr -> sr.getRecordId().value())
                    .toList();
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .leftCount(leftCount)
                    .rightCount(rightCount)
                    .duplicateSourceRecordIds(rightRecordIds)
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.DUPLICATE_RECORD,
                    leftAmount, null,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }

        // 检查业务状态
        if (!("CAPTURED".equalsIgnoreCase(leftSourceRecord.getSourceStatus())
                && "POSTED".equalsIgnoreCase(rightSourceRecord.getPostingStatus()))) {
            log.warn("The status of the source record was incorrect: {}, {}, {}, {}",
                    leftSourceRecord.getRecordId().value(), leftSourceRecord.getSourceStatus(),
                    rightSourceRecord.getRecordId().value(), rightSourceRecord.getPostingStatus());
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .actualLeftStatus(leftSourceRecord.getSourceStatus())
                    .actualRightStatus(rightSourceRecord.getPostingStatus())
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.STATUS_MISMATCH,
                    leftAmount, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }

        // 检查金额是否缺失
        if (leftAmount == null || rightAmount == null) {
            log.warn("Source record amount is missing: {}, {}, {}", businessKey, leftAmount, rightAmount);
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.MISSING_AMOUNT,
                    leftAmount, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    "{}"
            );
        }

        // 检查币种
        if (!leftAmount.currency().equals(rightAmount.currency())) {
            log.warn("The currency of the source record has difference: {}, {}, {}, {}",
                    leftSourceRecord.getRecordId().value(), JsonUtils.toJson(leftSourceRecord.getAmount()),
                    rightSourceRecord.getRecordId().value(), JsonUtils.toJson(rightSourceRecord.getAmount()));
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .actualLeftStatus(leftSourceRecord.getSourceStatus())
                    .actualRightStatus(rightSourceRecord.getPostingStatus())
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.CURRENCY_MISMATCH,
                    leftAmount, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }

        // 检查金额
        if (leftAmount.amount().compareTo(rightAmount.amount()) != 0) {
            log.warn("The amount of the source record has difference: {}, {}",
                    leftSourceRecord.getAmount().amount(), rightSourceRecord.getAmount().amount());
            MatchRecordDetail.AmountMismatch amountMismatch = MatchRecordDetail.AmountMismatch.builder()
                    .differenceAmount(leftSourceRecord.getAmount().amount()
                            .subtract(rightSourceRecord.getAmount().amount()).toPlainString())
                    .differenceCurrency(leftSourceRecord.getAmount().currency().value())
                    .build();
            MatchRecordDetail detail = MatchRecordDetail.builder()
                    .amountMismatch(amountMismatch)
                    .build();
            return buildMatchResult(
                    run, businessKey, ReconciliationMatchStatus.MISMATCHED,
                    ReconciliationDifferenceType.AMOUNT_MISMATCH,
                    leftAmount, rightAmount,
                    JsonUtils.toJson(sourceRecordIds),
                    JsonUtils.toJson(detail)
            );
        }

        // 构建匹配成功结果
        return buildMatchResult(
                run, businessKey, ReconciliationMatchStatus.MATCHED,
                null, leftAmount, rightAmount,
                JsonUtils.toJson(sourceRecordIds), "{}"
        );
    }

    private ReconciliationMatchResult buildMatchResult(ReconciliationRun run,
                                                       String businessKey,
                                                       ReconciliationMatchStatus status,
                                                       ReconciliationDifferenceType differenceType,
                                                       Money leftAmount,
                                                       Money rightAmount,
                                                       String sourceRecordIds,
                                                       String details) {
        return ReconciliationMatchResult.builder()
                .matchResultId(ReconciliationMatchResultId.of(distributedIdGenerator.nextId()))
                .runId(run.getRunId())
                .ruleCode(run.getRuleCode())
                .businessKey(businessKey)
                .status(status)
                .differenceType(differenceType)
                .leftAmount(leftAmount)
                .rightAmount(rightAmount)
                .sourceRecordIds(sourceRecordIds)
                .details(details)
                .createdAt(Instant.now())
                .build();
    }
}
