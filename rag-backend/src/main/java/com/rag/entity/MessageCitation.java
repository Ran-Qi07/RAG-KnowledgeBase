package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 回答引用实体，对应表 message_citations。
 * 保存回答与知识片段的对应关系及定位信息快照，
 * 保证历史回答在文档更新后仍可回看当时的引用内容。
 */
@Data
@TableName("message_citations")
public class MessageCitation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属助手消息 ID */
    private Long messageId;

    /** 回答中的引用编号，对应正文里的 [n] */
    private Integer refIndex;

    /** Elasticsearch 片段 ID */
    private String chunkId;

    private Long documentId;
    private String documentName;
    private Integer pageNo;
    private String section;

    /** 引用片段原文快照 */
    private String snippet;

    /** true=回答实际引用；false=检索到但未被引用 */
    private Boolean cited;

    private LocalDateTime createdAt;
}
