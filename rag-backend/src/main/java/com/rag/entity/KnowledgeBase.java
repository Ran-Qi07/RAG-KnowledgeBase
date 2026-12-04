package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库实体，对应表 knowledge_bases。
 * status: DRAFT 草稿 / PUBLISHED 已发布（普通用户可检索）/ DISABLED 停用。
 * 检索参数保存在库级别，未配置时使用全局默认值。
 */
@Data
@TableName("knowledge_bases")
public class KnowledgeBase {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所有者：NULL=管理员创建的共享知识库；非空=用户自建私有知识库 */
    private Long ownerId;

    private String name;
    private String description;

    /** DRAFT / PUBLISHED / DISABLED */
    private String status;

    /** 向量检索召回数 */
    private Integer vectorTopK;

    /** BM25 检索召回数 */
    private Integer bm25TopK;

    /** 重排后保留的片段数 */
    private Integer rerankTopN;

    /** 重排分数阈值，低于视为无依据 */
    private Double scoreThreshold;

    /** 索引版本号，重建索引时递增 */
    private Integer indexVersion;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
