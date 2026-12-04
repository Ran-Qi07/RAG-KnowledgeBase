package com.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.rag.common.BizException;
import com.rag.dto.DocumentDtos;
import com.rag.entity.Document;
import com.rag.entity.DocumentChunk;
import com.rag.entity.IngestionJob;
import com.rag.entity.IngestionOutbox;
import com.rag.entity.KnowledgeBase;
import com.rag.mapper.DocumentChunkMapper;
import com.rag.mapper.DocumentMapper;
import com.rag.mapper.IngestionJobMapper;
import com.rag.mapper.IngestionOutboxMapper;
import com.rag.service.storage.FileStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 文档服务：上传、在线新建、列表、重试、删除、分块预览、下载。
 *
 * 权限：所有方法先通过 KbAccessService 校验知识库可管理/可读，
 *      用户只能操作自己知识库下的文档（管理员除外）。
 *
 * 核心设计（Outbox 模式）：文档记录、处理任务、外发事件在同一个 MySQL
 * 事务中写入，后台发布器再投递 Redis Streams，保证任务不丢。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    /** 支持的文件类型（小写扩展名） */
    private static final Set<String> SUPPORTED_TYPES = Set.of(
            "pdf", "docx", "xlsx", "pptx", "txt", "md", "html", "htm");

    /** 在线新建文档的最大正文字数（字符） */
    private static final int MAX_TEXT_LENGTH = 1_000_000;

    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper chunkMapper;
    private final IngestionJobMapper jobMapper;
    private final IngestionOutboxMapper outboxMapper;
    private final FileStorage fileStorage;
    private final KbAccessService kbAccess;

    // ==================== 上传 ====================

    /** 批量上传：每个文件独立处理，单个失败不影响其他文件 */
    public DocumentDtos.UploadResultVO upload(Long kbId, List<MultipartFile> files, Long userId) {
        KnowledgeBase kb = kbAccess.mustManageable(kbId, userId);

        DocumentDtos.UploadResultVO result = new DocumentDtos.UploadResultVO();
        result.setAccepted(new ArrayList<>());
        result.setSkipped(new ArrayList<>());

        for (MultipartFile file : files) {
            try {
                result.getAccepted().add(doUploadOne(kb, file));
            } catch (BizException e) {
                result.getSkipped().add(
                        new DocumentDtos.SkippedFile(file.getOriginalFilename(), e.getMessage()));
            } catch (Exception e) {
                log.error("上传文件失败: {}", file.getOriginalFilename(), e);
                result.getSkipped().add(
                        new DocumentDtos.SkippedFile(file.getOriginalFilename(), "上传失败: " + e.getMessage()));
            }
        }
        return result;
    }

    /** 上传单个文件（独立事务） */
    @Transactional
    public DocumentDtos.DocumentVO doUploadOne(KnowledgeBase kb, MultipartFile file) {
        String originalName = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        String ext = extensionOf(originalName);
        if (!SUPPORTED_TYPES.contains(ext)) {
            throw new BizException("不支持的文件类型: " + ext);
        }
        if (file.isEmpty()) {
            throw new BizException("文件内容为空");
        }

        String hash = sha256(file);
        String relPath = storageRelPath(ext);
        try {
            fileStorage.save(file, relPath);
        } catch (IOException e) {
            throw new BizException("文件保存失败: " + e.getMessage());
        }

        Document doc = createDocumentRecord(kb, originalName, ext, file.getSize(), relPath, hash);
        return toVO(doc);
    }

    // ==================== 在线新建文档 ====================

    /**
     * 在线新建文本文档：把标题与正文写成 .md 文件，
     * 复用与上传完全相同的解析→分块→向量化→建索引管线。
     */
    @Transactional
    public DocumentDtos.DocumentVO createFromText(Long kbId, String title, String content, Long userId) {
        KnowledgeBase kb = kbAccess.mustManageable(kbId, userId);

        String safeTitle = sanitizeFileName(title);
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw new BizException("文档内容不能为空");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new BizException("文档内容过长，请拆分后分别创建");
        }

        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        String hash = sha256(bytes);
        String relPath = storageRelPath("md");
        try {
            fileStorage.saveBytes(bytes, relPath);
        } catch (IOException e) {
            throw new BizException("文档保存失败: " + e.getMessage());
        }

        Document doc = createDocumentRecord(
                kb, safeTitle + ".md", "md", (long) bytes.length, relPath, hash);
        return toVO(doc);
    }

    // ==================== 查询 ====================

    /** 文档分页列表（知识库可读即可查看） */
    public Page<DocumentDtos.DocumentVO> page(Long kbId, int page, int size, Long userId) {
        kbAccess.mustReadable(kbId, userId);
        Page<Document> result = documentMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<Document>()
                        .eq(Document::getKbId, kbId)
                        .ne(Document::getStatus, "DELETED")
                        .orderByDesc(Document::getCreatedAt));
        Page<DocumentDtos.DocumentVO> voPage = new Page<>(page, size, result.getTotal());
        voPage.setRecords(result.getRecords().stream().map(this::toVO).toList());
        return voPage;
    }

    /** 分块预览（查看知识库文档内容） */
    public List<DocumentDtos.ChunkVO> listChunks(Long kbId, Long documentId, Long userId) {
        kbAccess.mustReadable(kbId, userId);
        Document doc = mustExistInKb(kbId, documentId);
        if ((doc.getChunkCount() == null || doc.getChunkCount() == 0)
                && !"COMPLETED".equals(doc.getStatus())) {
            throw new BizException("文档尚未处理完成，暂无内容");
        }
        return chunkMapper.selectList(new LambdaQueryWrapper<DocumentChunk>()
                        .eq(DocumentChunk::getDocumentId, doc.getId())
                        .orderByAsc(DocumentChunk::getChunkIndex))
                .stream().map(c -> {
                    DocumentDtos.ChunkVO vo = new DocumentDtos.ChunkVO();
                    vo.setChunkId(c.getChunkId());
                    vo.setChunkIndex(c.getChunkIndex());
                    vo.setPageNo(c.getPageNo());
                    vo.setSection(c.getSection());
                    vo.setContent(c.getContent());
                    return vo;
                }).toList();
    }

    // ==================== 重试与删除 ====================

    /** 重试失败文档：版本 +1，重新走处理流程 */
    @Transactional
    public void retry(Long kbId, Long documentId, Long userId) {
        kbAccess.mustManageable(kbId, userId);
        Document doc = mustExistInKb(kbId, documentId);
        if (!"FAILED".equals(doc.getStatus())) {
            throw new BizException("只有失败的文档才能重试");
        }
        doc.setStatus("PENDING");
        doc.setFailReason(null);
        doc.setVersion(doc.getVersion() + 1);
        documentMapper.updateById(doc);
        createIngestionTask(doc);
    }

    /**
     * 删除文档：标记 DELETED → 发送异步清理事件 → 删除分块与原始文件。
     */
    @Transactional
    public void delete(Long kbId, Long documentId, Long userId) {
        kbAccess.mustManageable(kbId, userId);
        Document doc = mustExistInKb(kbId, documentId);

        doc.setStatus("DELETED");
        documentMapper.updateById(doc);

        IngestionOutbox event = new IngestionOutbox();
        event.setEventType("document.delete.requested");
        event.setPayload("{\"document_id\":" + doc.getId() + "}");
        event.setStatus("NEW");
        outboxMapper.insert(event);

        chunkMapper.delete(new LambdaQueryWrapper<DocumentChunk>()
                .eq(DocumentChunk::getDocumentId, doc.getId()));
        fileStorage.delete(doc.getStoragePath());
    }

    // ==================== 下载 ====================

    /** 下载结果：原始文件名 + 输入流 */
    public record DocumentDownload(String fileName, InputStream stream) {
    }

    /** 下载文档原始文件（只读权限即可） */
    public DocumentDownload download(Long kbId, Long documentId, Long userId) {
        kbAccess.mustReadable(kbId, userId);
        Document doc = mustExistInKb(kbId, documentId);
        try {
            return new DocumentDownload(doc.getFileName(), fileStorage.open(doc.getStoragePath()));
        } catch (IOException e) {
            throw new BizException("文件不存在或已被清理");
        }
    }

    // ==================== 内部工具 ====================

    /** 校验文档属于指定知识库且未删除 */
    private Document mustExistInKb(Long kbId, Long documentId) {
        Document doc = documentMapper.selectById(documentId);
        if (doc == null || !kbId.equals(doc.getKbId()) || "DELETED".equals(doc.getStatus())) {
            throw new BizException(404, "文档不存在");
        }
        return doc;
    }

    /**
     * 写文档记录 + 处理任务 + 外发事件（同一事务），供上传与在线新建复用。
     */
    private Document createDocumentRecord(KnowledgeBase kb, String fileName, String fileType,
                                          long fileSize, String relPath, String hash) {
        Long dup = documentMapper.selectCount(new LambdaQueryWrapper<Document>()
                .eq(Document::getKbId, kb.getId())
                .eq(Document::getFileHash, hash)
                .ne(Document::getStatus, "DELETED"));
        if (dup > 0) {
            fileStorage.delete(relPath);
            throw new BizException("相同内容的文档已存在");
        }

        Document doc = new Document();
        doc.setKbId(kb.getId());
        doc.setFileName(fileName);
        doc.setFileType(fileType);
        doc.setFileSize(fileSize);
        doc.setStoragePath(relPath);
        doc.setFileHash(hash);
        doc.setStatus("PENDING");
        doc.setChunkCount(0);
        doc.setVersion(1);
        documentMapper.insert(doc);

        createIngestionTask(doc);
        return doc;
    }

    /** 创建处理任务并写入外发事件（必须与调用方处于同一事务） */
    private void createIngestionTask(Document doc) {
        String taskId = UUID.randomUUID().toString();

        IngestionJob job = new IngestionJob();
        job.setTaskId(taskId);
        job.setDocumentId(doc.getId());
        job.setStatus("PENDING");
        job.setRetryCount(0);
        jobMapper.insert(job);

        IngestionOutbox event = new IngestionOutbox();
        event.setEventType("ingestion.requested");
        event.setPayload(String.format(
                "{\"task_id\":\"%s\",\"document_id\":%d,\"kb_id\":%d,"
                        + "\"file_path\":\"%s\",\"file_name\":\"%s\",\"file_type\":\"%s\",\"version\":%d}",
                taskId, doc.getId(), doc.getKbId(),
                fileStorage.absolutePath(doc.getStoragePath()).replace("\\", "\\\\"),
                doc.getFileName().replace("\"", "\\\""), doc.getFileType(), doc.getVersion()));
        event.setStatus("NEW");
        outboxMapper.insert(event);
    }

    /** 按 年/月/uuid.扩展名 生成存储路径 */
    private String storageRelPath(String ext) {
        return LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"))
                + "/" + UUID.randomUUID() + "." + ext;
    }

    /** 清理文件名中的路径与非法字符 */
    private String sanitizeFileName(String title) {
        String name = title == null ? "" : title.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        if (name.isEmpty()) {
            name = "未命名文档";
        }
        return name.length() > 100 ? name.substring(0, 100) : name;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }

    private String sha256(MultipartFile file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            try (var in = file.getInputStream()) {
                int n;
                while ((n = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, n);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new BizException("计算文件哈希失败");
        }
    }

    private String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (Exception e) {
            throw new BizException("计算文件哈希失败");
        }
    }

    private DocumentDtos.DocumentVO toVO(Document doc) {
        DocumentDtos.DocumentVO vo = new DocumentDtos.DocumentVO();
        vo.setId(doc.getId());
        vo.setKbId(doc.getKbId());
        vo.setFileName(doc.getFileName());
        vo.setFileType(doc.getFileType());
        vo.setFileSize(doc.getFileSize());
        vo.setStatus(doc.getStatus());
        vo.setFailReason(doc.getFailReason());
        vo.setChunkCount(doc.getChunkCount());
        vo.setVersion(doc.getVersion());
        vo.setCreatedAt(doc.getCreatedAt());
        return vo;
    }
}
