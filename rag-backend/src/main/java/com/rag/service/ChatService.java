package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.rag.common.BizException;
import com.rag.config.RagProperties;
import com.rag.dto.ChatDtos;
import com.rag.entity.Conversation;
import com.rag.entity.KnowledgeBase;
import com.rag.entity.Message;
import com.rag.entity.MessageCitation;
import com.rag.mapper.MessageCitationMapper;
import com.rag.mapper.MessageMapper;
import com.rag.service.ai.RagAiClient;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 问答服务（系统核心链路）。
 *
 * 流程：
 *  1. 校验会话归属与知识库状态；
 *  2. 保存用户消息，加载最近历史；
 *  3. 调用 Python RAG 服务（SSE），把 token 实时转发给浏览器；
 *  4. 流结束后把完整回答与引用一次性写入 MySQL；
 *  5. 用户停止/浏览器断开时取消 Python 调用，已生成内容按 PARTIAL 保存。
 *
 * 并发控制：同一会话同一时间只允许一个正在生成的回答（内存锁）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private final ConversationService conversationService;
    private final KbAccessService kbAccessService;
    private final MessageMapper messageMapper;
    private final MessageCitationMapper citationMapper;
    private final RagAiClient aiClient;
    private final RagProperties properties;
    /** 编程式事务：流式线程中手动控制事务边界，比 @Transactional 更清晰 */
    private final TransactionTemplate transactionTemplate;

    /** 正在生成回答的会话 ID 集合（单机内存锁即可，多实例时可改 Redis SETNX） */
    private final Set<Long> generatingConversations = ConcurrentHashMap.newKeySet();

    /** 虚拟线程池（Java 21）：每个问答一个轻量线程，阻塞读流也不浪费资源 */
    private final ExecutorService chatExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    public void shutdown() {
        chatExecutor.shutdown();
    }

    /**
     * 发起问答，返回 SSE 发射器。
     * Controller 直接把 SseEmitter 交给 Spring MVC，本方法立即返回，实际生成在线程池执行。
     */
    public SseEmitter chat(Long userId, ChatDtos.ChatRequest request) {
        // ---- 前置校验（同步执行，校验失败直接抛异常走统一异常处理）----
        Conversation conversation = conversationService.getOwned(userId, request.getConversationId());
        if (conversation.getKnowledgeBaseId() == null) {
            throw new BizException("会话未绑定知识库");
        }
        // 共享已发布库或用户自己的知识库才允许问答（权限集中在 KbAccessService）
        KnowledgeBase kb = kbAccessService.mustChattable(
                conversation.getKnowledgeBaseId(), userId);
        if (!generatingConversations.add(conversation.getId())) {
            throw new BizException("当前会话正在生成回答，请稍候");
        }

        // 保存用户提问
        Message userMessage = new Message();
        userMessage.setConversationId(conversation.getId());
        userMessage.setRole("USER");
        userMessage.setContent(request.getQuestion());
        userMessage.setStatus("COMPLETED");
        messageMapper.insert(userMessage);

        // 加载最近历史（在当前提问之前）
        List<Map<String, String>> history = loadRecentHistory(conversation.getId(),
                properties.getRetrieval().getHistoryRounds());

        SseEmitter emitter = new SseEmitter((long) properties.getAiReadTimeoutMs() + 30_000);

        // 异步执行生成流程
        chatExecutor.submit(() -> doStreamChat(userId, conversation, kb, request.getQuestion(),
                history, emitter));
        return emitter;
    }

    /** 实际的流式生成流程（在线程池中运行） */
    private void doStreamChat(Long userId, Conversation conversation, KnowledgeBase kb,
                              String question, List<Map<String, String>> history,
                              SseEmitter emitter) {
        StringBuilder answerBuffer = new StringBuilder();
        final JsonNode[] citationsHolder = {null};
        final Integer[] usageHolder = {null, null};
        String traceId = UUID.randomUUID().toString();

        RagAiClient.ChatAiRequest aiRequest = new RagAiClient.ChatAiRequest(
                traceId, userId, conversation.getId(), question, history,
                kb.getId(), kb.getVectorTopK(), kb.getBm25TopK(),
                kb.getRerankTopN(), kb.getScoreThreshold());

        // 用数组包一层以便在匿名回调中修改
        final boolean[] doneReceived = {false};

        RagAiClient.ChatStreamHandle handle = aiClient.streamChat(aiRequest,
                new RagAiClient.ChatStreamListener() {
                    @Override
                    public void onToken(String content) {
                        answerBuffer.append(content);
                        sendEvent(emitter, "token", Map.of("content", content));
                    }

                    @Override
                    public void onCitations(JsonNode items) {
                        citationsHolder[0] = items;
                    }

                    @Override
                    public void onUsage(Integer promptTokens, Integer completionTokens) {
                        usageHolder[0] = promptTokens;
                        usageHolder[1] = completionTokens;
                    }

                    @Override
                    public void onDone() {
                        doneReceived[0] = true;
                    }

                    @Override
                    public void onError(String message) {
                        // 错误统一在流读取结束后处理
                        log.warn("RAG 服务返回错误: traceId={}, message={}", traceId, message);
                    }
                });

        // 浏览器断开或超时时取消对 Python 的调用
        emitter.onCompletion(handle::cancel);
        emitter.onTimeout(handle::cancel);

        try {
            String answer = answerBuffer.toString();
            if (answer.isBlank() && !doneReceived[0]) {
                // 什么都没生成：视为失败
                sendEvent(emitter, "error", Map.of("message", "回答生成失败，请稍后重试"));
                saveAssistantMessage(conversation.getId(), "", "FAILED",
                        citationsHolder[0], usageHolder);
            } else {
                // 正常结束或部分生成：持久化回答与引用
                String status = doneReceived[0] ? "COMPLETED" : "PARTIAL";
                Long messageId = saveAssistantMessage(conversation.getId(), answer, status,
                        citationsHolder[0], usageHolder);
                sendEvent(emitter, "citations",
                        citationsHolder[0] == null ? List.of() : citationsHolder[0]);
                sendEvent(emitter, "done", Map.of("messageId", messageId, "status", status));
            }
            emitter.complete();
        } catch (Exception e) {
            log.error("问答流程异常: traceId={}", traceId, e);
            sendEventQuietly(emitter, "error", Map.of("message", "系统异常，请稍后重试"));
            emitter.completeWithError(e);
        } finally {
            generatingConversations.remove(conversation.getId());
        }
    }

    /**
     * 保存助手消息与引用（事务）。
     * 引用内容来自 Python 返回的 citations 事件（已做过编号校验）。
     */
    private Long saveAssistantMessage(Long conversationId, String content, String status,
                                      JsonNode citations, Integer[] usage) {
        return transactionTemplate.execute(tx -> {
            Message message = new Message();
            message.setConversationId(conversationId);
            message.setRole("ASSISTANT");
            message.setContent(content);
            message.setStatus(status);
            message.setPromptTokens(usage[0]);
            message.setCompletionTokens(usage[1]);
            messageMapper.insert(message);

            if (citations != null && citations.isArray()) {
                for (JsonNode item : citations) {
                    MessageCitation citation = new MessageCitation();
                    citation.setMessageId(message.getId());
                    citation.setRefIndex(item.path("ref_index").asInt());
                    citation.setChunkId(item.path("chunk_id").asText());
                    citation.setDocumentId(item.path("document_id").isNumber()
                            ? item.path("document_id").asLong() : null);
                    citation.setDocumentName(item.path("document_name").asText(null));
                    citation.setPageNo(item.path("page_no").isNumber()
                            ? item.path("page_no").asInt() : null);
                    citation.setSection(item.path("section").asText(null));
                    citation.setSnippet(item.path("snippet").asText(null));
                    citation.setCited(item.path("cited").asBoolean(true));
                    citationMapper.insert(citation);
                }
            }
            return message.getId();
        });
    }

    /** 加载最近 N 轮历史（一轮 = 一问一答），按时间正序返回 */
    private List<Map<String, String>> loadRecentHistory(Long conversationId, int rounds) {
        List<Message> recent = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getConversationId, conversationId)
                .eq(Message::getStatus, "COMPLETED")
                .orderByDesc(Message::getId)
                .last("LIMIT " + (rounds * 2)));
        // 反转为正序
        List<Map<String, String>> history = new ArrayList<>();
        for (int i = recent.size() - 1; i >= 0; i--) {
            Message m = recent.get(i);
            history.add(Map.of(
                    "role", m.getRole(),
                    "content", m.getContent() == null ? "" : m.getContent()));
        }
        return history;
    }

    /** 发送 SSE 事件（发送失败说明浏览器已断开，忽略即可） */
    private void sendEvent(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data));
        } catch (IOException | IllegalStateException e) {
            log.debug("SSE 发送失败（浏览器可能已断开）: {}", e.getMessage());
        }
    }

    private void sendEventQuietly(SseEmitter emitter, String event, Object data) {
        try {
            sendEvent(emitter, event, data);
        } catch (Exception ignored) {
        }
    }
}
