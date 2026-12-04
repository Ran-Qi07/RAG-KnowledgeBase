package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档实体，对应表 documents。
 * status 状态机：PENDING→PARSING→CHUNKING→EMBEDDING→INDEXING→COMPLETED / FAILED；
 * DELETED 表示已删除（软标记，异步清理 ES 与文件）。
 */
@Data
@TableName("documents")
public class Document {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属知识库 */
    private Long kbId;

    /** 原始文件名 */
    private String fileName;

    /** 文件类型：pdf/docx/xlsx/pptx/txt/md/html */
    private String fileType;

    private Long fileSize;

    /** 存储相对路径 */
    private String storagePath;

    /** SHA-256 文件哈希，同一知识库内按 (hash, version) 去重 */
    private String fileHash;

    /** PENDING/PARSING/CHUNKING/EMBEDDING/INDEXING/COMPLETED/FAILED/DELETED */
    private String status;

    private String failReason;

    /** 已生成的片段数量 */
    private Integer chunkCount;

    /** 文档版本，重新处理时递增 */
    private Integer version;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
