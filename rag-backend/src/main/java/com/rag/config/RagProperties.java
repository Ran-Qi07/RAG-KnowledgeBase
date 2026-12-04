package com.rag.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 系统自定义配置（application.yml 中 rag.* 前缀）。
 * 集中管理 Python 服务地址、服务间令牌、存储、队列与检索默认参数。
 */
@Data
@Component
@ConfigurationProperties(prefix = "rag")
public class RagProperties {

    /** Python LangChain RAG 服务地址 */
    private String aiServiceUrl;

    /** Java 与 Python 之间的服务间认证令牌（请求头 X-Internal-Token） */
    private String internalToken;

    /** 连接 Python 服务超时（毫秒） */
    private int aiConnectTimeoutMs = 10000;

    /** 读取 Python 服务超时（毫秒），流式回答可能持续较久 */
    private int aiReadTimeoutMs = 300000;

    /** 文件存储配置 */
    private Storage storage = new Storage();

    /** Redis Streams 队列配置 */
    private Stream stream = new Stream();

    /** 检索默认参数 */
    private Retrieval retrieval = new Retrieval();

    @Data
    public static class Storage {
        /** local=本地磁盘；minio 预留 */
        private String type = "local";
        /** 本地存储根目录 */
        private String localDir = "./data/files";
    }

    @Data
    public static class Stream {
        /** 文档处理请求队列 */
        private String ingestionRequests = "rag:ingestion:requests";
        /** 处理结果事件队列 */
        private String ingestionEvents = "rag:ingestion:events";
        /** 后端消费者组名 */
        private String consumerGroup = "rag-backend";
    }

    @Data
    public static class Retrieval {
        private int vectorTopK = 20;
        private int bm25TopK = 20;
        private int rrfCandidates = 30;
        private int rerankTopN = 8;
        /** 多轮对话携带的最近消息轮数 */
        private int historyRounds = 6;
    }
}
