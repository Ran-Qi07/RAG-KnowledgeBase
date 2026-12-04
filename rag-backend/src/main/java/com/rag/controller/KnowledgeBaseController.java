package com.rag.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.Result;
import com.rag.dto.KbDtos;
import com.rag.security.SecurityUtils;
import com.rag.service.AuditService;
import com.rag.service.KnowledgeBaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 用户端知识库控制器（/api/kb）。
 *
 * 普通用户在此管理自己的私有知识库：
 *  - 新建/编辑/删除；
 *  - 查看问答可选知识库（共享已发布 + 自己的）。
 * 管理员同样可使用这些接口管理任何知识库（权限由 KbAccessService 判定）。
 */
@RestController
@RequestMapping("/api/kb")
@RequiredArgsConstructor
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;
    private final AuditService auditService;

    /** 问答可选知识库：共享已发布 + 我的 */
    @GetMapping("/available")
    public Result<List<KbDtos.KbVO>> available() {
        return Result.ok(knowledgeBaseService.listAvailableForChat(SecurityUtils.currentUserId()));
    }

    /** 共享已发布知识库（保留兼容） */
    @GetMapping("/published")
    public Result<List<KbDtos.KbVO>> published() {
        return Result.ok(knowledgeBaseService.listPublished());
    }

    /** 我的知识库分页列表 */
    @GetMapping("/mine")
    public Result<Page<KbDtos.KbVO>> mine(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "10") int size,
                                          @RequestParam(required = false) String keyword) {
        return Result.ok(knowledgeBaseService.pageMine(
                SecurityUtils.currentUserId(), page, size, keyword));
    }

    /** 新建私有知识库（创建即可用于问答） */
    @PostMapping
    public Result<KbDtos.KbVO> create(@Valid @RequestBody KbDtos.SaveRequest req,
                                      HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        KbDtos.KbVO vo = knowledgeBaseService.createForUser(userId, req);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(),
                "USER_KB_CREATE", "新建知识库: " + req.getName(), request.getRemoteAddr());
        return Result.ok(vo);
    }

    /** 编辑知识库（所有者或管理员） */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody KbDtos.SaveRequest req,
                               HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        knowledgeBaseService.update(id, req, userId);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(),
                "USER_KB_UPDATE", "编辑知识库: " + id, request.getRemoteAddr());
        return Result.ok();
    }

    /** 删除知识库（级联删除文档与索引） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        knowledgeBaseService.delete(id, userId);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(),
                "USER_KB_DELETE", "删除知识库: " + id, request.getRemoteAddr());
        return Result.ok();
    }
}
