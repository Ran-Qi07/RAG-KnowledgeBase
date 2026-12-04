package com.rag.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.Result;
import com.rag.dto.ConversationDtos;
import com.rag.security.SecurityUtils;
import com.rag.service.ConversationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 会话控制器：我的会话列表、创建、重命名、删除、历史消息。
 */
@RestController
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;

    /** 我的会话分页列表 */
    @GetMapping
    public Result<Page<ConversationDtos.ConversationVO>> page(@RequestParam(defaultValue = "1") int page,
                                                              @RequestParam(defaultValue = "50") int size) {
        return Result.ok(conversationService.pageMyConversations(SecurityUtils.currentUserId(), page, size));
    }

    /** 创建会话 */
    @PostMapping
    public Result<ConversationDtos.ConversationVO> create(
            @Valid @RequestBody ConversationDtos.CreateRequest req) {
        return Result.ok(conversationService.create(SecurityUtils.currentUserId(), req));
    }

    /** 重命名会话 */
    @PutMapping("/{id}/title")
    public Result<Void> rename(@PathVariable Long id,
                               @Valid @RequestBody ConversationDtos.RenameRequest req) {
        conversationService.rename(SecurityUtils.currentUserId(), id, req.getTitle());
        return Result.ok();
    }

    /** 删除会话 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        conversationService.delete(SecurityUtils.currentUserId(), id);
        return Result.ok();
    }

    /** 会话历史消息（含引用） */
    @GetMapping("/{id}/messages")
    public Result<List<ConversationDtos.MessageVO>> messages(@PathVariable Long id) {
        return Result.ok(conversationService.listMessages(SecurityUtils.currentUserId(), id));
    }
}
