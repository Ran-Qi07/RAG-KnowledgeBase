package com.rag.service;

import com.rag.entity.AuditLog;
import com.rag.mapper.AuditLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 审计日志服务。
 * 记录登录、知识库管理、文档管理、用户管理等关键操作；
 * 异步写入，不影响主流程性能。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    /**
     * 记录一条审计日志。
     *
     * @param userId   操作用户 ID（登录失败时可能为 null）
     * @param username 操作用户名
     * @param action   操作类型，如 LOGIN / LOGIN_FAIL / KB_CREATE / DOC_DELETE
     * @param detail   操作详情
     * @param ip       来源 IP
     */
    @Async
    public void record(Long userId, String username, String action, String detail, String ip) {
        try {
            AuditLog entry = new AuditLog();
            entry.setUserId(userId);
            entry.setUsername(username);
            entry.setAction(action);
            entry.setDetail(detail);
            entry.setIp(ip);
            auditLogMapper.insert(entry);
        } catch (Exception e) {
            // 审计失败不影响主流程，只记录错误
            log.error("写入审计日志失败: {}", e.getMessage());
        }
    }
}
