package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档片段实体，对应表 document_chunks。
 * 片段原文与页码/章节定位存 MySQL（事实来源），
 * ES 中保存同样的 chunk_id 用于检索命中后回查。
 */
@Data
@TableName("document_chunks")
public class DocumentChunk {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 全局唯一片段 ID（UUID），与 ES 文档 _id 一致 */
    private String chunkId;

    private Long documentId;
    private Long kbId;

    /** 片段在文档内的序号 */
    private Integer chunkIndex;

    private String content;

    private Integer pageNo;
    private String section;

    private LocalDateTime createdAt;
}
