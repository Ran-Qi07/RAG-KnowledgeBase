package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外发事件表（Outbox 模式），对应表 ingestion_outbox。
 * 业务写入与事件写入在同一个 MySQL 事务中完成，
 * 由后台定时器投递到 Redis Streams，保证"不丢任务"。
 */
@Data
@TableName("ingestion_outbox")
public class IngestionOutbox {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 事件类型：ingestion.requested / document.delete.requested */
    private String eventType;

    /** JSON 格式事件内容 */
    private String payload;

    /** NEW=待投递 / SENT=已投递 */
    private String status;

    private LocalDateTime createdAt;
    private LocalDateTime sentAt;
}
