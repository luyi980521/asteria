package io.asteria.reconciliation.application.parser;

import io.asteria.common.application.port.DistributedIdGenerator;
import io.asteria.common.domain.exception.BusinessException;
import io.asteria.common.domain.valueobject.CurrencyCode;
import io.asteria.common.domain.valueobject.Money;
import io.asteria.common.util.JsonUtils;
import io.asteria.reconciliation.application.model.PaymentCaptureExportRecord;
import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;
import io.asteria.reconciliation.domain.enums.ReconciliationSourceType;
import io.asteria.reconciliation.domain.valueobject.ReconciliationSourceRecordId;
import io.asteria.reconciliation.infrastructure.file.FileSchemaValidator;
import io.asteria.reconciliation.infrastructure.file.ReconciliationCsvReader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.function.Consumer;

/**
 * 根据文件协议选择来源快照映射，CSV 解码由共享协议读取器完成。
 */
@Component
@RequiredArgsConstructor
public class CsvFileParser implements FileParser {

    /** 按记录回调的 CSV 读取器 */
    private final ReconciliationCsvReader reader;

    /**
     * {@inheritDoc}
     */
    @Override
    public long parse(InputStream input, String recordType, Integer schemaVersion, DistributedIdGenerator ids,
                      Consumer<ReconciliationSourceRecord> consumer) throws IOException {

        if (FileSchemaValidator.recordClass(schemaVersion, recordType) == PaymentCaptureExportRecord.class) {
            return reader.read(input, schemaVersion, PaymentCaptureExportRecord.class,
                    row -> consumer.accept(capture(row, ids)));
        }
        throw new BusinessException("Unsupported source record mapping: " + recordType);
    }

    /**
     * 捕获事件按事件标识关联凭证。不可变事件使用版本零，发布状态仅保留在原始快照中。
     *
     * @param row 捕获事件快照
     * @param ids 来源快照主键生成器
     * @return 支付来源记录
     */
    private ReconciliationSourceRecord capture(PaymentCaptureExportRecord row, DistributedIdGenerator ids) {
        return ReconciliationSourceRecord.builder()
                .recordId(ReconciliationSourceRecordId.of(ids.nextId()))
                .sourceType(ReconciliationSourceType.PAYMENT)
                .sourceRecordId(row.eventId())
                .sourceVersion(0L)
                .businessKey("PAYMENT:" + row.eventId())
                .occurredAt(row.capturedAt())
                .amount(Money.ofNonNegative(row.amount(), CurrencyCode.of(row.currency())))
                .sourceStatus(row.eventType())
                .payload(JsonUtils.toJson(row))
                .createdAt(Instant.now())
                .build();
    }
}
