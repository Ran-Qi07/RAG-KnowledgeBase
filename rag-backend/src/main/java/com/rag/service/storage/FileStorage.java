package com.rag.service.storage;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * 文件存储抽象。
 * 默认实现为本地磁盘（LocalFileStorage），后续可扩展 MinIO 实现，
 * 通过配置 rag.storage.type 切换。
 */
public interface FileStorage {

    /**
     * 保存上传文件。
     *
     * @param file    上传文件
     * @param relPath 相对路径（如 2026/12/xxxx.pdf）
     */
    void save(MultipartFile file, String relPath) throws IOException;

    /** 保存字节内容（在线新建文本文档时使用） */
    void saveBytes(byte[] content, String relPath) throws IOException;

    /** 打开文件输入流（供 Python 处理失败排查或将来预览） */
    InputStream open(String relPath) throws IOException;

    /** 删除文件（文档删除时调用） */
    void delete(String relPath);

    /** 返回文件在磁盘上的绝对路径（Python 与 Java 同机部署时直接传路径） */
    String absolutePath(String relPath);
}
