package com.rag.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库相关请求/响应对象集合。
 */
public final class KbDtos {

    private KbDtos() {
    }

    /** 新建/编辑知识库请求 */
    @Data
    public static class SaveRequest {
        @NotBlank(message = "知识库名称不能为空")
        @Size(max = 128, message = "名称最长 128 字")
        private String name;

        @Size(max = 512, message = "描述最长 512 字")
        private String description;

        /** 向量召回数，默认 20 */
        private Integer vectorTopK;
        /** BM25 召回数，默认 20 */
        private Integer bm25TopK;
        /** 重排保留数，默认 8 */
        private Integer rerankTopN;
        /** 重排分数阈值 */
        private Double scoreThreshold;
    }

    /** 知识库视图对象 */
    @Data
    public static class KbVO {
        private Long id;
        /** 所有者 ID：null 表示共享库 */
        private Long ownerId;
        /** 所有者用户名（共享库为空） */
        private String ownerName;
        private String name;
        private String description;
        private String status;
        private Integer vectorTopK;
        private Integer bm25TopK;
        private Integer rerankTopN;
        private Double scoreThreshold;
        private Integer indexVersion;
        /** 文档数量（列表页展示用） */
        private Long documentCount;
        private LocalDateTime updatedAt;
    }
}
