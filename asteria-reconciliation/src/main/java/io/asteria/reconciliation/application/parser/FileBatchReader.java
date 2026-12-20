package io.asteria.reconciliation.application.parser;

import io.asteria.common.application.port.DistributedIdGenerator;
import io.asteria.reconciliation.application.port.ObjectStorageClient;
import io.asteria.reconciliation.domain.entity.ReconciliationFileBatch;
import io.asteria.reconciliation.domain.entity.ReconciliationSourceRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;

/**
 * 打开单个文件批次的对象流并在解析结束或失败后关闭。
 */
@Component
@RequiredArgsConstructor
public class FileBatchReader {

    /** 文件对象存储端口 */
    private final ObjectStorageClient storage;

    /** 来源文件解析器 */
    private final FileParser parser;

    /** 来源快照主键生成器 */
    private final DistributedIdGenerator ids;

    /**
     * 同步读取文件，逐条交付来源快照。
     *
     * @param batch 文件批次
     * @param consumer 单条快照处理函数
     * @return 已交付的记录数
     * @throws IOException 打开、读取、解析或关闭文件失败
     */
    public long read(ReconciliationFileBatch batch, Consumer<ReconciliationSourceRecord> consumer) throws IOException {
        try (InputStream input = storage.get(batch.getObjectKey())) {
            return parser.parse(input, batch.getRecordType(), batch.getSchemaVersion(), ids, consumer);
        }
    }
}
