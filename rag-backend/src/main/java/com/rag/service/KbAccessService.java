package com.rag.service;

import com.rag.common.BizException;
import com.rag.entity.KnowledgeBase;
import com.rag.mapper.KnowledgeBaseMapper;
import com.rag.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 知识库权限服务（权限判断的唯一入口）。
 *
 * 权限规则（已与需求确认）：
 *  - owner_id = NULL：管理员创建的共享知识库，所有用户可问答；
 *  - owner_id = 用户：用户私有知识库，仅创建者可用；
 *  - 管理员对任何知识库都具有完全管理权限；
 *  - 越权访问统一返回 404，避免暴露资源是否存在。
 */
@Service
@RequiredArgsConstructor
public class KbAccessService {

    private final KnowledgeBaseMapper kbMapper;

    /** 按 ID 获取知识库，不存在抛 404 */
    public KnowledgeBase mustExist(Long kbId) {
        KnowledgeBase kb = kbMapper.selectById(kbId);
        if (kb == null) {
            throw new BizException(404, "知识库不存在");
        }
        return kb;
    }

    /** 当前用户是否为该知识库的所有者或管理员 */
    public boolean canManage(KnowledgeBase kb, Long userId) {
        return SecurityUtils.isAdmin() || (userId != null && userId.equals(kb.getOwnerId()));
    }

    /**
     * 校验"可管理"：用于编辑、删除、上传/删除文档等操作。
     */
    public KnowledgeBase mustManageable(Long kbId, Long userId) {
        KnowledgeBase kb = mustExist(kbId);
        if (!canManage(kb, userId)) {
            throw new BizException(404, "知识库不存在");
        }
        return kb;
    }

    /**
     * 校验"可查看"：用于文档列表、分块预览、下载。
     * 共享已发布库对所有登录用户可读；私有库仅所有者与管理员可读。
     */
    public KnowledgeBase mustReadable(Long kbId, Long userId) {
        KnowledgeBase kb = mustExist(kbId);
        boolean shared = kb.getOwnerId() == null && "PUBLISHED".equals(kb.getStatus());
        boolean owner = userId != null && userId.equals(kb.getOwnerId());
        if (!shared && !owner && !SecurityUtils.isAdmin()) {
            throw new BizException(404, "知识库不存在");
        }
        return kb;
    }

    /**
     * 校验"可问答"：已发布，且共享库或当前用户自己的库。
     * 管理员不代用户问答私有库。
     */
    public KnowledgeBase mustChattable(Long kbId, Long userId) {
        KnowledgeBase kb = mustExist(kbId);
        boolean published = "PUBLISHED".equals(kb.getStatus());
        boolean allowed = published
                && (kb.getOwnerId() == null || kb.getOwnerId().equals(userId));
        if (!allowed) {
            throw new BizException(404, "知识库不可用");
        }
        return kb;
    }
}
