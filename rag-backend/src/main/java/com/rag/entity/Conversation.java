package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户会话实体，对应表 conversations。
 * 每个会话属于一个用户，并绑定一个知识库（可为空，表示未选择）。
 */
@Data
@TableName("conversations")
public class Conversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 ID，任何查询都必须带此条件防止水平越权 */
    private Long userId;

    /** 绑定的知识库 ID */
    private Long knowledgeBaseId;

    private String title;

    /** 是否归档（归档后不在默认列表显示） */
    private Boolean archived;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
