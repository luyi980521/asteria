package io.asteria.reconciliation.application.parser;

import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;

/**
 * 文件解析器接口定义
 */
public interface FileParser {

    ReconciliationSourceRecord parse();
}
