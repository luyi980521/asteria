package io.asteria.reconciliation.application.parser;

import io.asteria.common.application.port.DistributedIdGenerator;
import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;

/**
 * 将文件中的每条来源快照同步交给调用方。
 */
public interface FileParser {

    /**
     * 逐条解析，回调失败时立即停止，输入流始终由调用方关闭。
     *
     * @param input 文件流
     * @param recordType 文件记录类型
     * @param schemaVersion 文件协议版本
     * @param ids 来源快照主键生成器
     * @param consumer 单条快照处理函数
     * @return 成功回调的记录数
     * @throws IOException 读取或 CSV 格式错误
     * @throws IllegalArgumentException 不支持的协议版本或记录类型
     */
    long parse(InputStream input, String recordType, Integer schemaVersion, DistributedIdGenerator ids,
               Consumer<ReconciliationSourceRecord> consumer) throws IOException;
}
