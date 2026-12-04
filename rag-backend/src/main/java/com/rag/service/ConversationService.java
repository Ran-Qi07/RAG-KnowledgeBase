package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.BizException;
import com.rag.dto.ConversationDtos;
import com.rag.entity.Conversation;
import com.rag.entity.KnowledgeBase;
import com.rag.entity.Message;
import com.rag.entity.MessageCitation;
import com.rag.mapper.ConversationMapper;
import com.rag.mapper.KnowledgeBaseMapper;
import com.rag.mapper.MessageCitationMapper;
import com.rag.mapper.MessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 会话服务：会话的增删改查与历史消息查询。
 * 安全要点：所有查询/修改都强制附加 user_id 条件，防止水平越权。
 */
@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final MessageCitationMapper citationMapper;
    private final KnowledgeBaseMapper kbMapper;
    /** 知识库权限判断 */
    private final KbAccessService kbAccess;

    /** 我的会话列表（按更新时间倒序分页） */
    public Page<ConversationDtos.ConversationVO> pageMyConversations(Long userId, int page, int size) {
        Page<Conversation> result = conversationMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getArchived, false)
                        .orderByDesc(Conversation::getUpdatedAt));

        // 批量取知识库名称，避免 N+1 查询
        List<Long> kbIds = result.getRecords().stream()
                .map(Conversation::getKnowledgeBaseId).distinct().toList();
        Map<Long, KnowledgeBase> kbMap = kbIds.isEmpty() ? Map.of()
                : kbMapper.selectBatchIds(kbIds).stream()
                        .collect(Collectors.toMap(KnowledgeBase::getId, Function.identity()));

        Page<ConversationDtos.ConversationVO> voPage = new Page<>(page, size, result.getTotal());
        voPage.setRecords(result.getRecords().stream().map(c -> {
            ConversationDtos.ConversationVO vo = new ConversationDtos.ConversationVO();
            vo.setId(c.getId());
            vo.setTitle(c.getTitle());
            vo.setKnowledgeBaseId(c.getKnowledgeBaseId());
            vo.setKnowledgeBaseName(kbMap.containsKey(c.getKnowledgeBaseId())
                    ? kbMap.get(c.getKnowledgeBaseId()).getName() : null);
            vo.setArchived(c.getArchived());
            vo.setUpdatedAt(c.getUpdatedAt());
            return vo;
        }).toList());
        return voPage;
    }

    /** 创建会话：知识库必须共享已发布或属于当前用户 */
    @Transactional
    public ConversationDtos.ConversationVO create(Long userId, ConversationDtos.CreateRequest req) {
        KnowledgeBase kb = kbAccess.mustChattable(req.getKnowledgeBaseId(), userId);
        Conversation c = new Conversation();
        c.setUserId(userId);
        c.setKnowledgeBaseId(req.getKnowledgeBaseId());
        c.setTitle(req.getTitle() == null || req.getTitle().isBlank() ? "新会话" : req.getTitle());
        c.setArchived(false);
        conversationMapper.insert(c);

        ConversationDtos.ConversationVO vo = new ConversationDtos.ConversationVO();
        vo.setId(c.getId());
        vo.setTitle(c.getTitle());
        vo.setKnowledgeBaseId(c.getKnowledgeBaseId());
        vo.setKnowledgeBaseName(kb.getName());
        vo.setArchived(false);
        vo.setUpdatedAt(c.getUpdatedAt());
        return vo;
    }

    /** 重命名 */
    @Transactional
    public void rename(Long userId, Long conversationId, String title) {
        Conversation c = getOwned(userId, conversationId);
        c.setTitle(title);
        conversationMapper.updateById(c);
    }

    /** 删除会话（连同消息与引用一起删除） */
    @Transactional
    public void delete(Long userId, Long conversationId) {
        Conversation c = getOwned(userId, conversationId);
        List<Message> messages = messageMapper.selectList(
                new LambdaQueryWrapper<Message>().eq(Message::getConversationId, c.getId()));
        if (!messages.isEmpty()) {
            List<Long> messageIds = messages.stream().map(Message::getId).toList();
            citationMapper.delete(new LambdaQueryWrapper<MessageCitation>()
                    .in(MessageCitation::getMessageId, messageIds));
            messageMapper.deleteBatchIds(messageIds);
        }
        conversationMapper.deleteById(c.getId());
    }

    /** 查询会话历史消息（含引用），按时间正序 */
    public List<ConversationDtos.MessageVO> listMessages(Long userId, Long conversationId) {
        Conversation c = getOwned(userId, conversationId);
        List<Message> messages = messageMapper.selectList(
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getConversationId, c.getId())
                        .orderByAsc(Message::getId));

        // 批量取引用，避免逐条查询
        List<Long> assistantIds = messages.stream()
                .filter(m -> "ASSISTANT".equals(m.getRole()))
                .map(Message::getId).toList();
        Map<Long, List<MessageCitation>> citationMap = assistantIds.isEmpty() ? Map.of()
                : citationMapper.selectList(new LambdaQueryWrapper<MessageCitation>()
                        .in(MessageCitation::getMessageId, assistantIds)
                        .orderByAsc(MessageCitation::getRefIndex))
                        .stream().collect(Collectors.groupingBy(MessageCitation::getMessageId));

        return messages.stream().map(m -> {
            ConversationDtos.MessageVO vo = new ConversationDtos.MessageVO();
            vo.setId(m.getId());
            vo.setRole(m.getRole());
            vo.setContent(m.getContent());
            vo.setStatus(m.getStatus());
            vo.setCreatedAt(m.getCreatedAt());
            if ("ASSISTANT".equals(m.getRole())) {
                vo.setCitations(citationMap.getOrDefault(m.getId(), List.of()).stream()
                        .map(this::toCitationVO).toList());
            }
            return vo;
        }).toList();
    }

    /**
     * 获取会话并校验归属：不属于当前用户时按"不存在"处理，不暴露他人数据存在性。
     */
    public Conversation getOwned(Long userId, Long conversationId) {
        Conversation c = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getUserId, userId));
        if (c == null) {
            throw new BizException(404, "会话不存在");
        }
        return c;
    }

    private ConversationDtos.CitationVO toCitationVO(MessageCitation mc) {
        ConversationDtos.CitationVO vo = new ConversationDtos.CitationVO();
        vo.setRefIndex(mc.getRefIndex());
        vo.setChunkId(mc.getChunkId());
        vo.setDocumentId(mc.getDocumentId());
        vo.setDocumentName(mc.getDocumentName());
        vo.setPageNo(mc.getPageNo());
        vo.setSection(mc.getSection());
        vo.setSnippet(mc.getSnippet());
        vo.setCited(mc.getCited());
        return vo;
    }
}
