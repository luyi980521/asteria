package io.asteria.reconciliation.application.parser;

import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;

/**
 * CSV 文件解析器
 */
public class CsvFileParser implements FileParser {

    @Override
    public ReconciliationSourceRecord parse() {
        return ReconciliationSourceRecord.builder()
                .build();
    }
}
