package com.rag.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.rag.common.BizException;
import com.rag.common.Result;
import com.rag.dto.ChatDtos;
import com.rag.entity.AnswerFeedback;
import com.rag.entity.Message;
import com.rag.entity.Conversation;
import com.rag.mapper.AnswerFeedbackMapper;
import com.rag.mapper.ConversationMapper;
import com.rag.mapper.MessageMapper;
import com.rag.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 回答反馈控制器：对某条助手消息点赞/点踩。
 * 同一用户对同一消息重复反馈时执行更新（唯一键约束保证）。
 */
@RestController
@RequestMapping("/api/feedback")
@RequiredArgsConstructor
public class FeedbackController {

    private final AnswerFeedbackMapper feedbackMapper;
    private final MessageMapper messageMapper;
    private final ConversationMapper conversationMapper;

    @PostMapping
    @Transactional
    public Result<Void> submit(@Valid @RequestBody ChatDtos.FeedbackRequest req) {
        Long userId = SecurityUtils.currentUserId();

        // 校验消息存在且属于当前用户的会话（防越权反馈他人消息）
        Message message = messageMapper.selectById(req.getMessageId());
        if (message == null) {
            throw new BizException(404, "消息不存在");
        }
        Conversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getId, message.getConversationId())
                        .eq(Conversation::getUserId, userId));
        if (conversation == null) {
            throw new BizException(404, "消息不存在");
        }

        AnswerFeedback existing = feedbackMapper.selectOne(
                new LambdaQueryWrapper<AnswerFeedback>()
                        .eq(AnswerFeedback::getMessageId, req.getMessageId())
                        .eq(AnswerFeedback::getUserId, userId));
        if (existing != null) {
            existing.setScore(req.getScore());
            existing.setComment(req.getComment());
            feedbackMapper.updateById(existing);
        } else {
            AnswerFeedback feedback = new AnswerFeedback();
            feedback.setMessageId(req.getMessageId());
            feedback.setUserId(userId);
            feedback.setScore(req.getScore());
            feedback.setComment(req.getComment());
            feedbackMapper.insert(feedback);
        }
        return Result.ok();
    }
}
