package com.rag.controller;

import com.rag.dto.ChatDtos;
import com.rag.security.SecurityUtils;
import com.rag.service.ChatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 问答控制器。
 * POST /api/chat/stream 返回 SSE 流：
 *   event: token      回答增量
 *   event: citations  引用列表
 *   event: done       结束（含消息 ID）
 *   event: error      失败
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody ChatDtos.ChatRequest request) {
        return chatService.chat(SecurityUtils.currentUserId(), request);
    }
}
