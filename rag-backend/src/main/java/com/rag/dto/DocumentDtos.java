package com.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文档与分块相关请求/响应对象集合。
 */
public final class DocumentDtos {

    private DocumentDtos() {
    }

    /** 文档视图对象 */
    @Data
    public static class DocumentVO {
        private Long id;
        private Long kbId;
        private String fileName;
        private String fileType;
        private Long fileSize;
        private String status;
        private String failReason;
        private Integer chunkCount;
        private Integer version;
        private LocalDateTime createdAt;
    }

    /** 分块预览视图对象 */
    @Data
    public static class ChunkVO {
        private String chunkId;
        private Integer chunkIndex;
        private Integer pageNo;
        private String section;
        private String content;
    }

    /** 在线新建文本文档请求 */
    @Data
    public static class TextDocumentRequest {
        @NotBlank(message = "标题不能为空")
        @Size(max = 100, message = "标题最长 100 字")
        private String title;

        @NotBlank(message = "内容不能为空")
        private String content;
    }

    /** 批量上传结果 */
    @Data
    public static class UploadResultVO {
        /** 成功受理的文件 */
        private List<DocumentVO> accepted;
        /** 被跳过的文件及原因（如同知识库内重复） */
        private List<SkippedFile> skipped;
    }

    @Data
    public static class SkippedFile {
        private String fileName;
        private String reason;

        public SkippedFile(String fileName, String reason) {
            this.fileName = fileName;
            this.reason = reason;
        }
    }
}
