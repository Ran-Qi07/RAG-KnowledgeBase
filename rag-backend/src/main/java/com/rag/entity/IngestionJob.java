package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档处理任务实体，对应表 ingestion_jobs。
 * task_id 是幂等键：同一任务被重复投递时 Python 端可识别并跳过。
 */
@Data
@TableName("ingestion_jobs")
public class IngestionJob {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 全局唯一任务 ID */
    private String taskId;

    private Long documentId;

    /** PENDING / RUNNING / COMPLETED / FAILED */
    private String status;

    private Integer retryCount;
    private String failReason;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
