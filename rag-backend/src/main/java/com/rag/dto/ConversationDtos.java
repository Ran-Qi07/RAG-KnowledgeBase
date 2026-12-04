package com.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话与消息相关请求/响应对象集合。
 */
public final class ConversationDtos {

    private ConversationDtos() {
    }

    /** 创建会话请求 */
    @Data
    public static class CreateRequest {
        /** 绑定的知识库（必须已发布） */
        @NotNull(message = "请选择知识库")
        private Long knowledgeBaseId;

        @Size(max = 128, message = "标题最长 128 字")
        private String title;
    }

    /** 重命名会话请求 */
    @Data
    public static class RenameRequest {
        @NotBlank(message = "标题不能为空")
        @Size(max = 128, message = "标题最长 128 字")
        private String title;
    }

    /** 会话视图对象 */
    @Data
    public static class ConversationVO {
        private Long id;
        private String title;
        private Long knowledgeBaseId;
        private String knowledgeBaseName;
        private Boolean archived;
        private LocalDateTime updatedAt;
    }

    /** 消息视图对象（含引用列表） */
    @Data
    public static class MessageVO {
        private Long id;
        private String role;
        private String content;
        private String status;
        private LocalDateTime createdAt;
        /** 助手消息的引用列表 */
        private List<CitationVO> citations;
    }

    /** 引用视图对象 */
    @Data
    public static class CitationVO {
        private Integer refIndex;
        private String chunkId;
        private Long documentId;
        private String documentName;
        private Integer pageNo;
        private String section;
        private String snippet;
        /** true=回答实际引用 false=仅检索到 */
        private Boolean cited;
    }
}
