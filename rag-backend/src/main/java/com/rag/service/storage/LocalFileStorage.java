package com.rag.service.storage;

import com.rag.config.RagProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * 本地磁盘文件存储实现。
 * 文件保存在 rag.storage.local-dir 下，按 年/月 分目录存放。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "rag.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalFileStorage implements FileStorage {

    /** 存储根目录（绝对路径） */
    private final Path rootDir;

    public LocalFileStorage(RagProperties properties) {
        this.rootDir = Paths.get(properties.getStorage().getLocalDir()).toAbsolutePath().normalize();
    }

    @Override
    public void save(MultipartFile file, String relPath) throws IOException {
        Path target = resolveSafe(relPath);
        Files.createDirectories(target.getParent());
        Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public void saveBytes(byte[] content, String relPath) throws IOException {
        Path target = resolveSafe(relPath);
        Files.createDirectories(target.getParent());
        Files.write(target, content);
    }

    @Override
    public InputStream open(String relPath) throws IOException {
        return Files.newInputStream(resolveSafe(relPath));
    }

    @Override
    public void delete(String relPath) {
        try {
            Files.deleteIfExists(resolveSafe(relPath));
        } catch (IOException e) {
            // 文件删除失败只记日志，不阻断业务流程（可后台补偿）
            log.warn("删除文件失败: {} - {}", relPath, e.getMessage());
        }
    }

    @Override
    public String absolutePath(String relPath) {
        return resolveSafe(relPath).toString();
    }

    /**
     * 路径安全校验：防止 ../ 目录穿越攻击。
     * 解析后的路径必须仍在根目录之内。
     */
    private Path resolveSafe(String relPath) {
        Path target = rootDir.resolve(relPath).normalize();
        if (!target.startsWith(rootDir)) {
            throw new IllegalArgumentException("非法的文件路径");
        }
        return target;
    }
}
