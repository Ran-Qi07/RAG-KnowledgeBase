package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.config.RagProperties;
import com.rag.entity.Document;
import com.rag.entity.DocumentChunk;
import com.rag.entity.IngestionJob;
import com.rag.mapper.DocumentChunkMapper;
import com.rag.mapper.DocumentMapper;
import com.rag.mapper.IngestionJobMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 处理结果事件消费者。
 *
 * Python Worker 完成文档处理后会向 rag:ingestion:events 发布结果事件，
 * 本类以消费者组（rag-backend）方式读取并更新 MySQL：
 *  - ingestion.completed：文档置为 COMPLETED，记录片段数
 *  - ingestion.failed：文档置为 FAILED，记录失败原因
 *
 * 使用消费者组 + 显式 ACK，处理失败的消息会留在 Pending 列表，
 * 由定时兜底任务重新处理，保证不丢结果。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestionEventConsumer {

    private final StringRedisTemplate redisTemplate;
    private final RagProperties properties;
    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper chunkMapper;
    private final IngestionJobMapper jobMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 本实例的消费者名（单机部署固定即可） */
    private static final String CONSUMER_NAME = "backend-1";

    /** 启动时确保消费者组存在（不存在则创建） */
    @PostConstruct
    public void initGroup() {
        try {
            redisTemplate.opsForStream().createGroup(
                    properties.getStream().getIngestionEvents(), "rag-backend");
        } catch (Exception e) {
            // 组已存在时会报错，忽略即可
            log.debug("消费者组已存在或创建失败(忽略): {}", e.getMessage());
        }
    }

    /**
     * 每 2 秒拉取一次新事件（阻塞 1 秒）。
     * 拉取 → 处理 → ACK；处理异常则不 ACK，等待兜底重投。
     */
    @Scheduled(fixedDelay = 2000)
    public void pollEvents() {
        List<MapRecord<String, Object, Object>> records;
        try {
            records = redisTemplate.opsForStream().read(
                    Consumer.from(properties.getStream().getConsumerGroup(), CONSUMER_NAME),
                    StreamReadOptions.empty().count(20).block(Duration.ofSeconds(1)),
                    StreamOffset.create(properties.getStream().getIngestionEvents(), ReadOffset.lastConsumed()));
        } catch (Exception e) {
            log.warn("读取结果事件失败: {}", e.getMessage());
            return;
        }
        if (records == null || records.isEmpty()) {
            return;
        }

        for (MapRecord<String, Object, Object> record : records) {
            try {
                handleEvent(record.getValue());
                redisTemplate.opsForStream().acknowledge(
                        properties.getStream().getIngestionEvents(),
                        properties.getStream().getConsumerGroup(),
                        record.getId());
            } catch (Exception e) {
                log.error("处理结果事件失败，将等待重投: id={}, 原因={}",
                        record.getId(), e.getMessage());
            }
        }
    }

    /** 解析并处理一条事件 */
    private void handleEvent(Map<Object, Object> fields) {
        String type = str(fields.get("type"));
        Long documentId = Long.valueOf(str(fields.get("document_id")));
        String taskId = str(fields.get("task_id"));

        Document doc = documentMapper.selectById(documentId);
        if (doc == null) {
            log.warn("结果事件对应的文档不存在: documentId={}", documentId);
            return;
        }

        switch (type) {
            case "ingestion.chunks" -> {
                // 分块原文分批回传：Java 落库 MySQL，供"查看文档内容"功能使用
                saveChunkBatch(documentId, doc.getKbId(),
                        str(fields.get("batch_index")), str(fields.get("chunks")));
            }
            case "ingestion.completed" -> {
                doc.setStatus("COMPLETED");
                doc.setFailReason(null);
                doc.setChunkCount(Integer.valueOf(str(fields.getOrDefault("chunk_count", "0"))));
                documentMapper.updateById(doc);
                updateJob(taskId, "COMPLETED", null);
            }
            case "ingestion.progress" -> {
                // 处理中的阶段上报：PARSING/CHUNKING/EMBEDDING/INDEXING
                String stage = str(fields.get("stage"));
                doc.setStatus(stage);
                documentMapper.updateById(doc);
                updateJob(taskId, "RUNNING", null);
            }
            case "ingestion.failed" -> {
                String reason = str(fields.getOrDefault("reason", "未知错误"));
                doc.setStatus("FAILED");
                doc.setFailReason(reason.length() > 1000 ? reason.substring(0, 1000) : reason);
                documentMapper.updateById(doc);
                updateJob(taskId, "FAILED", reason);
            }
            default -> log.warn("未知事件类型: {}", type);
        }
    }

    /**
     * 保存一批分块：batch_index=0 时先删除该文档的旧分块，保证重试/重建时幂等。
     */
    private void saveChunkBatch(Long documentId, Long kbId, String batchIndex, String chunksJson) {
        if (chunksJson == null || chunksJson.isBlank()) {
            return;
        }
        if ("0".equals(batchIndex)) {
            chunkMapper.delete(new LambdaQueryWrapper<DocumentChunk>()
                    .eq(DocumentChunk::getDocumentId, documentId));
        }
        try {
            JsonNode nodes = objectMapper.readTree(chunksJson);
            for (JsonNode node : nodes) {
                DocumentChunk chunk = new DocumentChunk();
                chunk.setChunkId(node.path("chunk_id").asText());
                chunk.setDocumentId(documentId);
                chunk.setKbId(kbId);
                chunk.setChunkIndex(node.path("chunk_index").asInt());
                chunk.setContent(node.path("content").asText());
                chunk.setPageNo(node.path("page_no").isNumber() ? node.path("page_no").asInt() : null);
                chunk.setSection(node.path("section").isNull() ? null : node.path("section").asText());
                chunkMapper.insert(chunk);
            }
        } catch (Exception e) {
            log.error("保存分块失败: documentId={}, batch={}", documentId, batchIndex, e);
        }
    }

    private void updateJob(String taskId, String status, String reason) {
        if (taskId == null || taskId.isBlank()) {
            return;
        }
        IngestionJob job = jobMapper.selectOne(
                new LambdaQueryWrapper<IngestionJob>().eq(IngestionJob::getTaskId, taskId));
        if (job != null) {
            job.setStatus(status);
            job.setFailReason(reason);
            jobMapper.updateById(job);
        }
    }

    private String str(Object o) {
        return o == null ? "" : o.toString();
    }
}
