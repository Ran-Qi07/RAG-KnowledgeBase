package com.rag.controller.admin;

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

/**
 * 管理端-知识库管理控制器。
 *
 * 路径 /api/admin/** 在 SecurityConfig 中限定仅 ADMIN 角色可访问。
 * 管理员可管理全部知识库（共享库与用户私有库），列表包含所有者信息。
 */
@RestController
@RequestMapping("/api/admin/kb")
@RequiredArgsConstructor
public class AdminKnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;
    private final AuditService auditService;

    /** 分页列表（全部知识库） */
    @GetMapping
    public Result<Page<KbDtos.KbVO>> page(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "10") int size,
                                          @RequestParam(required = false) String keyword) {
        return Result.ok(knowledgeBaseService.pageForAdmin(page, size, keyword));
    }

    /** 新建共享知识库（owner 为空，草稿状态） */
    @PostMapping
    public Result<KbDtos.KbVO> create(@Valid @RequestBody KbDtos.SaveRequest req,
                                      HttpServletRequest request) {
        KbDtos.KbVO vo = knowledgeBaseService.createByAdmin(req);
        audit(request, "KB_CREATE", "新建共享知识库: " + req.getName());
        return Result.ok(vo);
    }

    /** 编辑任意知识库 */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody KbDtos.SaveRequest req,
                               HttpServletRequest request) {
        knowledgeBaseService.update(id, req, SecurityUtils.currentUserId());
        audit(request, "KB_UPDATE", "编辑知识库: " + id);
        return Result.ok();
    }

    /** 修改状态：发布 PUBLISHED / 停用 DISABLED / 草稿 DRAFT */
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id,
                                     @RequestParam String status,
                                     HttpServletRequest request) {
        knowledgeBaseService.changeStatus(id, status, SecurityUtils.currentUserId());
        audit(request, "KB_STATUS", "知识库 " + id + " 状态改为 " + status);
        return Result.ok();
    }

    /** 删除知识库（级联删除文档与索引） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        knowledgeBaseService.delete(id, SecurityUtils.currentUserId());
        audit(request, "KB_DELETE", "删除知识库: " + id);
        return Result.ok();
    }

    private void audit(HttpServletRequest request, String action, String detail) {
        auditService.record(SecurityUtils.currentUserId(),
                SecurityUtils.currentUser().getUsername(), action, detail,
                request.getRemoteAddr());
    }
}
