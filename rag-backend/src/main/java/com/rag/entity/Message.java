package com.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话消息实体，对应表 messages。
 * role=USER 是用户提问，role=ASSISTANT 是模型回答；
 * status: COMPLETED 完整 / PARTIAL 中断不完整 / FAILED 失败。
 */
@Data
@TableName("messages")
public class Message {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    /** USER / ASSISTANT */
    private String role;

    private String content;

    /** COMPLETED / PARTIAL / FAILED */
    private String status;

    private Integer promptTokens;
    private Integer completionTokens;

    private LocalDateTime createdAt;
}
