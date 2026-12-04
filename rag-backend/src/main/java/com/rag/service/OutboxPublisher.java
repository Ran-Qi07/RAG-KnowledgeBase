package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.rag.config.RagProperties;
import com.rag.entity.IngestionOutbox;
import com.rag.mapper.IngestionOutboxMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Outbox 事件发布器。
 *
 * 每 2 秒扫描一次 ingestion_outbox 中 status=NEW 的记录，
 * 逐条投递到 Redis Streams（rag:ingestion:requests），成功后标记 SENT。
 * 投递失败保持 NEW，下一轮自动重试 —— 保证任务最终一定送达。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxPublisher {

    private final IngestionOutboxMapper outboxMapper;
    private final StringRedisTemplate redisTemplate;
    private final RagProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 每轮最多投递条数，避免长事务 */
    private static final int BATCH_SIZE = 50;

    @Scheduled(fixedDelay = 2000)
    public void publishPendingEvents() {
        List<IngestionOutbox> pending = outboxMapper.selectList(
                new LambdaQueryWrapper<IngestionOutbox>()
                        .eq(IngestionOutbox::getStatus, "NEW")
                        .orderByAsc(IngestionOutbox::getId)
                        .last("LIMIT " + BATCH_SIZE));
        if (pending.isEmpty()) {
            return;
        }

        for (IngestionOutbox event : pending) {
            try {
                // 把 JSON payload 展平为 Stream 字段（Redis Stream 是扁平的 field-value 结构）
                JsonNode payload = objectMapper.readTree(event.getPayload());
                Map<String, String> fields = new java.util.HashMap<>();
                fields.put("event_type", event.getEventType());
                payload.fields().forEachRemaining(e ->
                        fields.put(e.getKey(), e.getValue().asText()));

                RecordId recordId = redisTemplate.opsForStream().add(
                        StreamRecords.mapBacked(fields)
                                .withStreamKey(properties.getStream().getIngestionRequests()));

                event.setStatus("SENT");
                event.setSentAt(LocalDateTime.now());
                outboxMapper.updateById(event);
                log.debug("事件已投递: id={}, type={}, record={}",
                        event.getId(), event.getEventType(), recordId);
            } catch (Exception e) {
                // 单条失败不影响其他事件；保持 NEW 状态等待下轮重试
                log.error("事件投递失败，将重试: id={}, 原因={}", event.getId(), e.getMessage());
            }
        }
    }
}
