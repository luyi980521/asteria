package io.asteria.reconciliation.infrastructure.persistence.converter;

import io.asteria.common.domain.valueobject.CurrencyCode;
import io.asteria.common.domain.valueobject.Money;
import io.asteria.reconciliation.domain.entity.ReconciliationMatchResult;
import io.asteria.reconciliation.domain.enums.ReconciliationDifferenceType;
import io.asteria.reconciliation.domain.enums.ReconciliationMatchStatus;
import io.asteria.reconciliation.domain.valueobject.ReconciliationMatchResultId;
import io.asteria.reconciliation.domain.valueobject.ReconciliationRunId;
import io.asteria.reconciliation.infrastructure.persistence.dataobject.ReconciliationMatchResultDO;
import org.springframework.stereotype.Component;

/**
 * ReconciliationMatchResult 与数据库行的显式转换；保留 String/TEXT JSON，不重复序列化。
 */
@Component
public class ReconciliationMatchResultPersistenceConverter {
    /**
     * 将类型化 ID、枚举及 Money 拆分为现有数据库列类型。
     */
    public ReconciliationMatchResultDO toDataObject(ReconciliationMatchResult domain) {
        return ReconciliationMatchResultDO.builder()
                .id(domain.getMatchResultId().value())
                .runId(domain.getRunId().value())
                .ruleCode(domain.getRuleCode())
                .businessKey(domain.getBusinessKey())
                .status(domain.getStatus().name())
                .differenceType(domain.getDifferenceType() == null ? null : domain.getDifferenceType().name())
                .leftAmount(domain.getLeftAmount() == null ? null : domain.getLeftAmount().amount())
                .leftCurrency(domain.getLeftAmount() == null ? null : domain.getLeftAmount().currency().value())
                .rightAmount(domain.getRightAmount() == null ? null : domain.getRightAmount().amount())
                .rightCurrency(domain.getRightAmount() == null ? null : domain.getRightAmount().currency().value())
                .sourceRecordIds(domain.getSourceRecordIds())
                .details(domain.getDetails())
                .createdAt(domain.getCreatedAt())
                .build();
    }

    /**
     * 从持久化数据恢复，重新执行 Builder 的基本领域约束。
     */
    public ReconciliationMatchResult toDomain(ReconciliationMatchResultDO dataObject) {
        return ReconciliationMatchResult.builder()
                .matchResultId(ReconciliationMatchResultId.of(dataObject.getId()))
                .runId(ReconciliationRunId.of(dataObject.getRunId()))
                .ruleCode(dataObject.getRuleCode())
                .businessKey(dataObject.getBusinessKey())
                .status(ReconciliationMatchStatus.valueOf(dataObject.getStatus()))
                .differenceType(dataObject.getDifferenceType() == null ? null : ReconciliationDifferenceType.valueOf(dataObject.getDifferenceType()))
                .leftAmount(dataObject.getLeftAmount() == null ? null : Money.ofNonNegative(dataObject.getLeftAmount(), CurrencyCode.of(dataObject.getLeftCurrency())))
                .rightAmount(dataObject.getRightAmount() == null ? null : Money.ofNonNegative(dataObject.getRightAmount(), CurrencyCode.of(dataObject.getRightCurrency())))
                .sourceRecordIds(dataObject.getSourceRecordIds())
                .details(dataObject.getDetails())
                .createdAt(dataObject.getCreatedAt())
                .build();
    }
}
