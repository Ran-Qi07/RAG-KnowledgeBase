package com.rag.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.Result;
import com.rag.dto.DocumentDtos;
import com.rag.security.SecurityUtils;
import com.rag.service.AuditService;
import com.rag.service.DocumentService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * 用户端文档控制器（/api/kb/{kbId}/documents）。
 *
 * 所有者与管理员可上传、在线新建、重试、删除文档；
 * 可读用户可查看分块内容与下载原文件。
 * 所有权限校验在 Service 层通过 KbAccessService 完成。
 */
@RestController
@RequestMapping("/api/kb/{kbId}/documents")
@RequiredArgsConstructor
public class UserDocumentController {

    private final DocumentService documentService;
    private final AuditService auditService;

    /** 文档分页列表 */
    @GetMapping
    public Result<Page<DocumentDtos.DocumentVO>> page(@PathVariable Long kbId,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "10") int size) {
        return Result.ok(documentService.page(kbId, page, size, SecurityUtils.currentUserId()));
    }

    /** 批量上传文件 */
    @PostMapping("/upload")
    public Result<DocumentDtos.UploadResultVO> upload(@PathVariable Long kbId,
                                                      @RequestParam("files") MultipartFile[] files,
                                                      HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        DocumentDtos.UploadResultVO result =
                documentService.upload(kbId, Arrays.asList(files), userId);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(), "USER_DOC_UPLOAD",
                "知识库 " + kbId + " 上传 " + result.getAccepted().size() + " 个文档",
                request.getRemoteAddr());
        return Result.ok(result);
    }

    /** 在线新建文本文档（标题 + 正文） */
    @PostMapping("/text")
    public Result<DocumentDtos.DocumentVO> createText(@PathVariable Long kbId,
                                                      @RequestBody DocumentDtos.TextDocumentRequest req,
                                                      HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        DocumentDtos.DocumentVO vo = documentService.createFromText(
                kbId, req.getTitle(), req.getContent(), userId);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(), "USER_DOC_CREATE",
                "知识库 " + kbId + " 新建文档: " + req.getTitle(), request.getRemoteAddr());
        return Result.ok(vo);
    }

    /** 重试失败文档 */
    @PostMapping("/{documentId}/retry")
    public Result<Void> retry(@PathVariable Long kbId, @PathVariable Long documentId) {
        documentService.retry(kbId, documentId, SecurityUtils.currentUserId());
        return Result.ok();
    }

    /** 删除文档 */
    @DeleteMapping("/{documentId}")
    public Result<Void> delete(@PathVariable Long kbId, @PathVariable Long documentId,
                               HttpServletRequest request) {
        Long userId = SecurityUtils.currentUserId();
        documentService.delete(kbId, documentId, userId);
        auditService.record(userId, SecurityUtils.currentUser().getUsername(), "USER_DOC_DELETE",
                "删除文档: " + documentId, request.getRemoteAddr());
        return Result.ok();
    }

    /** 查看文档内容（分块预览） */
    @GetMapping("/{documentId}/chunks")
    public Result<List<DocumentDtos.ChunkVO>> chunks(@PathVariable Long kbId,
                                                     @PathVariable Long documentId) {
        return Result.ok(documentService.listChunks(
                kbId, documentId, SecurityUtils.currentUserId()));
    }

    /** 下载原始文件 */
    @GetMapping("/{documentId}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable Long kbId,
                                                        @PathVariable Long documentId) {
        DocumentService.DocumentDownload file = documentService.download(
                kbId, documentId, SecurityUtils.currentUserId());
        String disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build().toString();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new InputStreamResource(file.stream()));
    }
}
