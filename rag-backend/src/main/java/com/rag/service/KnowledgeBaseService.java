package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.BizException;
import com.rag.dto.KbDtos;
import com.rag.entity.Document;
import com.rag.entity.IngestionOutbox;
import com.rag.entity.KnowledgeBase;
import com.rag.entity.User;
import com.rag.mapper.DocumentChunkMapper;
import com.rag.mapper.DocumentMapper;
import com.rag.mapper.IngestionOutboxMapper;
import com.rag.mapper.KnowledgeBaseMapper;
import com.rag.mapper.UserMapper;
import com.rag.service.storage.FileStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 知识库服务。
 *
 * 两类知识库：
 *  - 共享库（owner_id=NULL）：管理员创建，发布后全员可问答；
 *  - 私有库（owner_id=用户ID）：用户自建，仅创建者与管理员可管理，
 *    创建即为 PUBLISHED，创建者可立即用于问答。
 *
 * 删除知识库时级联删除其文档、分块与原始文件，并通过 Outbox
 * 异步通知 Python 清理 Elasticsearch 索引。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    /** 每个用户最多自建知识库数量（防滥用） */
    private static final int MAX_KB_PER_USER = 20;

    private final KnowledgeBaseMapper kbMapper;
    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper chunkMapper;
    private final IngestionOutboxMapper outboxMapper;
    private final UserMapper userMapper;
    private final FileStorage fileStorage;
    private final KbAccessService kbAccess;

    // ==================== 查询 ====================

    /** 管理端分页列表：包含共享库与所有用户私有库，显示所有者 */
    public Page<KbDtos.KbVO> pageForAdmin(int page, int size, String keyword) {
        Page<KnowledgeBase> result = kbMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KnowledgeBase>()
                        .like(keyword != null && !keyword.isBlank(), KnowledgeBase::getName, keyword)
                        .orderByDesc(KnowledgeBase::getUpdatedAt));

        // 批量查询所有者用户名，避免 N+1
        List<Long> ownerIds = result.getRecords().stream()
                .map(KnowledgeBase::getOwnerId).filter(Objects::nonNull).distinct().toList();
        Map<Long, String> ownerNames = ownerIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(ownerIds).stream()
                        .collect(Collectors.toMap(User::getId, User::getUsername));

        Page<KbDtos.KbVO> voPage = new Page<>(page, size, result.getTotal());
        voPage.setRecords(result.getRecords().stream()
                .map(kb -> toVO(kb, ownerNames.get(kb.getOwnerId()))).toList());
        return voPage;
    }

    /** 我的知识库分页（仅自己创建的） */
    public Page<KbDtos.KbVO> pageMine(Long userId, int page, int size, String keyword) {
        Page<KnowledgeBase> result = kbMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KnowledgeBase>()
                        .eq(KnowledgeBase::getOwnerId, userId)
                        .like(keyword != null && !keyword.isBlank(), KnowledgeBase::getName, keyword)
                        .orderByDesc(KnowledgeBase::getUpdatedAt));
        Page<KbDtos.KbVO> voPage = new Page<>(page, size, result.getTotal());
        voPage.setRecords(result.getRecords().stream().map(kb -> toVO(kb, null)).toList());
        return voPage;
    }

    /** 问答可选知识库：共享已发布库 + 当前用户自己的已发布库 */
    public List<KbDtos.KbVO> listAvailableForChat(Long userId) {
        return kbMapper.selectList(new LambdaQueryWrapper<KnowledgeBase>()
                        .eq(KnowledgeBase::getStatus, "PUBLISHED")
                        .and(w -> w.isNull(KnowledgeBase::getOwnerId)
                                .or().eq(KnowledgeBase::getOwnerId, userId))
                        .orderByDesc(KnowledgeBase::getUpdatedAt))
                .stream().map(kb -> toVO(kb, null)).toList();
    }

    /** 共享已发布知识库（保留旧接口兼容） */
    public List<KbDtos.KbVO> listPublished() {
        return kbMapper.selectList(new LambdaQueryWrapper<KnowledgeBase>()
                        .isNull(KnowledgeBase::getOwnerId)
                        .eq(KnowledgeBase::getStatus, "PUBLISHED")
                        .orderByDesc(KnowledgeBase::getUpdatedAt))
                .stream().map(kb -> toVO(kb, null)).toList();
    }

    // ==================== 创建与修改 ====================

    /** 管理员创建共享知识库（草稿状态，需发布） */
    @Transactional
    public KbDtos.KbVO createByAdmin(KbDtos.SaveRequest req) {
        KnowledgeBase kb = new KnowledgeBase();
        applyRequest(kb, req);
        kb.setOwnerId(null);
        kb.setStatus("DRAFT");
        kb.setIndexVersion(1);
        kbMapper.insert(kb);
        return toVO(kb, null);
    }

    /** 用户创建私有知识库（创建即可用） */
    @Transactional
    public KbDtos.KbVO createForUser(Long userId, KbDtos.SaveRequest req) {
        Long count = kbMapper.selectCount(
                new LambdaQueryWrapper<KnowledgeBase>().eq(KnowledgeBase::getOwnerId, userId));
        if (count >= MAX_KB_PER_USER) {
            throw new BizException("最多只能创建 " + MAX_KB_PER_USER + " 个知识库");
        }
        KnowledgeBase kb = new KnowledgeBase();
        applyRequest(kb, req);
        kb.setOwnerId(userId);
        kb.setStatus("PUBLISHED");
        kb.setIndexVersion(1);
        kbMapper.insert(kb);
        return toVO(kb, null);
    }

    /** 编辑知识库（所有者或管理员） */
    @Transactional
    public void update(Long id, KbDtos.SaveRequest req, Long userId) {
        KnowledgeBase kb = kbAccess.mustManageable(id, userId);
        applyRequest(kb, req);
        kbMapper.updateById(kb);
    }

    /** 修改状态（管理员发布/停用共享库；停用用户库将使其不可问答） */
    @Transactional
    public void changeStatus(Long id, String status, Long userId) {
        if (!List.of("DRAFT", "PUBLISHED", "DISABLED").contains(status)) {
            throw new BizException("非法的知识库状态");
        }
        KnowledgeBase kb = kbAccess.mustManageable(id, userId);
        kb.setStatus(status);
        kbMapper.updateById(kb);
    }

    /**
     * 删除知识库（所有者或管理员）：
     *  1. 删除全部文档记录、分块与原始文件（物理删除）；
     *  2. 写入知识库级删除事件，由 Python 异步清理 ES 索引；
     *  3. 删除知识库记录。
     */
    @Transactional
    public void delete(Long id, Long userId) {
        KnowledgeBase kb = kbAccess.mustManageable(id, userId);

        List<Document> docs = documentMapper.selectList(new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, kb.getId())
                .ne(Document::getStatus, "DELETED"));
        for (Document doc : docs) {
            chunkMapper.delete(new LambdaQueryWrapper<com.rag.entity.DocumentChunk>()
                    .eq(com.rag.entity.DocumentChunk::getDocumentId, doc.getId()));
            documentMapper.deleteById(doc.getId());
            fileStorage.delete(doc.getStoragePath());
        }

        IngestionOutbox event = new IngestionOutbox();
        event.setEventType("kb.delete.requested");
        event.setPayload("{\"kb_id\":" + kb.getId() + "}");
        event.setStatus("NEW");
        outboxMapper.insert(event);

        kbMapper.deleteById(kb.getId());
    }

    // ==================== 内部工具 ====================

    private void applyRequest(KnowledgeBase kb, KbDtos.SaveRequest req) {
        kb.setName(req.getName());
        kb.setDescription(req.getDescription());
        kb.setVectorTopK(req.getVectorTopK() != null ? req.getVectorTopK() : 20);
        kb.setBm25TopK(req.getBm25TopK() != null ? req.getBm25TopK() : 20);
        kb.setRerankTopN(req.getRerankTopN() != null ? req.getRerankTopN() : 8);
        kb.setScoreThreshold(req.getScoreThreshold() != null ? req.getScoreThreshold() : 0.0);
    }

    private KbDtos.KbVO toVO(KnowledgeBase kb, String ownerName) {
        KbDtos.KbVO vo = new KbDtos.KbVO();
        vo.setId(kb.getId());
        vo.setOwnerId(kb.getOwnerId());
        vo.setOwnerName(ownerName);
        vo.setName(kb.getName());
        vo.setDescription(kb.getDescription());
        vo.setStatus(kb.getStatus());
        vo.setVectorTopK(kb.getVectorTopK());
        vo.setBm25TopK(kb.getBm25TopK());
        vo.setRerankTopN(kb.getRerankTopN());
        vo.setScoreThreshold(kb.getScoreThreshold());
        vo.setIndexVersion(kb.getIndexVersion());
        vo.setUpdatedAt(kb.getUpdatedAt());
        vo.setDocumentCount(documentMapper.selectCount(new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, kb.getId())
                .ne(Document::getStatus, "DELETED")));
        return vo;
    }
}
