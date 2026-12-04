package com.rag.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.common.BizException;
import com.rag.config.RagProperties;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Python LangChain RAG 服务客户端。
 *
 * 调用 Python 的 /internal/chat 接口（SSE 流式），逐行读取事件并回调给上层。
 * 与 Python 的协议约定（每行一个 JSON）：
 *   {"type":"token","content":"..."}      回答增量
 *   {"type":"citations","items":[...]}    引用片段（生成结束后发送一次）
 *   {"type":"usage","prompt_tokens":n,"completion_tokens":n}
 *   {"type":"done"}                       正常结束
 *   {"type":"error","message":"..."}      失败
 *
 * 服务间认证：请求头 X-Internal-Token 与 Python 端配置一致。
 */
@Slf4j
@Component
public class RagAiClient {

    private final OkHttpClient client;
    private final RagProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RagAiClient(RagProperties properties) {
        this.properties = properties;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(properties.getAiConnectTimeoutMs(), TimeUnit.MILLISECONDS)
                // 流式回答可能持续数分钟，读超时给足
                .readTimeout(properties.getAiReadTimeoutMs(), TimeUnit.MILLISECONDS)
                .build();
    }

    /** Python 侧返回的一次问答调用句柄，支持取消（用户停止生成/浏览器断开） */
    public interface ChatStreamHandle {
        void cancel();
    }

    /** 事件回调 */
    public interface ChatStreamListener {
        void onToken(String content);

        void onCitations(JsonNode items);

        void onUsage(Integer promptTokens, Integer completionTokens);

        void onDone();

        void onError(String message);
    }

    /** 请求参数 */
    public record ChatAiRequest(
            String traceId,
            Long userId,
            Long conversationId,
            String question,
            /** 最近历史消息，role=USER/ASSISTANT */
            List<Map<String, String>> history,
            Long kbId,
            int vectorTopK,
            int bm25TopK,
            int rerankTopN,
            double scoreThreshold) {
    }

    /**
     * 发起流式问答（阻塞式读取，调用方应在线程池中执行）。
     *
     * @return 调用句柄，可用于取消
     */
    public ChatStreamHandle streamChat(ChatAiRequest req, ChatStreamListener listener) {
        try {
            String json = objectMapper.writeValueAsString(Map.of(
                    "trace_id", req.traceId(),
                    "user_id", req.userId(),
                    "conversation_id", req.conversationId(),
                    "question", req.question(),
                    "history", req.history(),
                    "kb_id", req.kbId(),
                    "vector_top_k", req.vectorTopK(),
                    "bm25_top_k", req.bm25TopK(),
                    "rerank_top_n", req.rerankTopN(),
                    "score_threshold", req.scoreThreshold()));

            Request request = new Request.Builder()
                    .url(properties.getAiServiceUrl() + "/internal/chat")
                    .header("X-Internal-Token", properties.getInternalToken())
                    .post(RequestBody.create(json, MediaType.get("application/json")))
                    .build();

            // 异步执行 HTTP 调用，返回后可随时 cancel
            okhttp3.Call call = client.newCall(request);

            // 在调用线程中读取流（本方法由 ChatService 的线程池调用）
            try (Response response = call.execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    listener.onError("RAG 服务响应异常: HTTP " + response.code());
                    return call::cancel;
                }
                readSseStream(response.body().source(), listener);
            }
            return call::cancel;
        } catch (IOException e) {
            log.error("调用 RAG 服务失败", e);
            listener.onError("RAG 服务不可用: " + e.getMessage());
            return () -> {
            };
        }
    }

    /**
     * 逐行读取 SSE 流。
     * SSE 格式：以 "data: " 开头的行是数据，空行是事件分隔。
     * Python 端每行 data 就是一个完整 JSON，这里直接按行解析。
     */
    private void readSseStream(BufferedSource source, ChatStreamListener listener) throws IOException {
        while (!source.exhausted()) {
            String line = source.readUtf8Line();
            if (line == null) {
                break;
            }
            if (!line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.isEmpty()) {
                continue;
            }
            JsonNode node;
            try {
                node = objectMapper.readTree(data);
            } catch (Exception e) {
                log.warn("无法解析 RAG 事件: {}", data);
                continue;
            }
            switch (node.path("type").asText()) {
                case "token" -> listener.onToken(node.path("content").asText());
                case "citations" -> listener.onCitations(node.path("items"));
                case "usage" -> listener.onUsage(
                        node.path("prompt_tokens").isInt() ? node.path("prompt_tokens").asInt() : null,
                        node.path("completion_tokens").isInt() ? node.path("completion_tokens").asInt() : null);
                case "done" -> listener.onDone();
                case "error" -> listener.onError(node.path("message").asText("未知错误"));
                default -> log.debug("忽略未知事件类型: {}", node.path("type").asText());
            }
        }
    }

    /** 简单健康检查（管理端/监控可用） */
    public boolean pingAiService() {
        try {
            Request request = new Request.Builder()
                    .url(properties.getAiServiceUrl() + "/health")
                    .get().build();
            try (Response response = client.newCall(request).execute()) {
                return response.isSuccessful();
            }
        } catch (Exception e) {
            return false;
        }
    }
}
