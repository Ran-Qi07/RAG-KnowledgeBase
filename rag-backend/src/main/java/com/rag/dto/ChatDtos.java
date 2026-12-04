package com.rag.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 问答与反馈相关请求对象集合。
 */
public final class ChatDtos {

    private ChatDtos() {
    }

    /** 提问请求（SSE 流式回答） */
    @Data
    public static class ChatRequest {
        @NotNull(message = "会话 ID 不能为空")
        private Long conversationId;

        @NotNull(message = "问题不能为空")
        @Size(max = 2000, message = "问题最长 2000 字")
        private String question;
    }

    /** 回答反馈请求 */
    @Data
    public static class FeedbackRequest {
        @NotNull(message = "消息 ID 不能为空")
        private Long messageId;

        /** 1=赞 -1=踩 */
        @NotNull(message = "评分不能为空")
        @Min(-1)
        @Max(1)
        private Integer score;

        @Size(max = 512, message = "反馈内容最长 512 字")
        private String comment;
    }
}
