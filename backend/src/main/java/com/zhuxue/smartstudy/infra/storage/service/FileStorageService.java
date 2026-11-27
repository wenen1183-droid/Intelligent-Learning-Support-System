package com.zhuxue.smartstudy.infra.storage.service;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.zhuxue.smartstudy.infra.storage.mapper.FileRecordMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 文件落盘与登记（file_record）。
 * 上传目录通过 app.storage.upload-dir 配置，必须是不可被 Web 直接访问的本地目录。
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private final FileRecordMapper fileRecordMapper;
    private final AppProperties properties;

    public FileStorageService(FileRecordMapper fileRecordMapper, AppProperties properties) {
        this.fileRecordMapper = fileRecordMapper;
        this.properties = properties;
    }

    /**
     * 保存文件内容并登记到 file_record，返回登记记录（含 storagePath）。
     */
    public FileRecord store(byte[] content, String originalName, String mimeType, String bizType) {
        return store(content, originalName, mimeType, bizType, SecurityUtils.currentUserId());
    }

    /**
     * 保存文件内容并登记到 file_record（显式指定上传者）。
     * V2.11 M5：知识图解图片在异步线程生成，无请求上下文，由调用方传入任务创建教师 ID。
     */
    public FileRecord store(byte[] content, String originalName, String mimeType, String bizType, Long uploaderId) {
        return doStore(content, originalName, mimeType, bizType, uploaderId, false);
    }

    /**
     * 保存为永久文件（不参与 TEMP 过期清理），用于知识图解生成的图片与 PDF 等业务资产。
     */
    public FileRecord storePermanent(byte[] content, String originalName, String mimeType, String bizType, Long uploaderId) {
        return doStore(content, originalName, mimeType, bizType, uploaderId, true);
    }

    private FileRecord doStore(byte[] content, String originalName, String mimeType, String bizType,
                               Long uploaderId, boolean permanent) {
        String safeName = sanitizeFileName(originalName);
        String extension = extensionOf(safeName);
        String storedName = UUID.randomUUID().toString().replace("-", "") + extension;
        Path targetDir = Paths.get(properties.getStorage().getUploadDir(), bizType.toLowerCase());
        Path target = targetDir.resolve(storedName);
        try {
            Files.createDirectories(targetDir);
            Files.write(target, content);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL, "文件保存失败");
        }

        FileRecord record = new FileRecord();
        record.setUploaderId(uploaderId);
        record.setBizType(bizType);
        record.setOriginalName(safeName);
        record.setStoredName(storedName);
        record.setStoragePath(target.toAbsolutePath().toString());
        record.setMimeType(mimeType == null || mimeType.isBlank() ? "application/octet-stream" : mimeType);
        record.setSizeBytes((long) content.length);
        record.setSha256(sha256(content));
        if (permanent) {
            // 永久资产：不设置过期时间，清理任务只处理 status=TEMP 且已过期的记录
            record.setStatus("ACTIVE");
        } else {
            record.setStatus("TEMP");
            record.setExpireAt(LocalDateTime.now().plusHours(24));
        }
        fileRecordMapper.insert(record);
        return record;
    }

    /** 读取登记文件的字节内容（供代理下载接口使用） */
    public byte[] readBytes(FileRecord record) {
        if (record == null || record.getStoragePath() == null || record.getStoragePath().isBlank()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件记录不存在");
        }
        try {
            return Files.readAllBytes(Paths.get(record.getStoragePath()));
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL, "文件读取失败");
        }
    }

    /** 按 ID 查询文件登记记录（知识图解资源代理用） */
    public FileRecord findRecordById(Long id) {
        FileRecord record = fileRecordMapper.selectById(id);
        if (record == null || "DELETED".equals(record.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件记录不存在或已清理");
        }
        return record;
    }

    /**
     * 静默删除磁盘文件并把 file_record 置为 DELETED；文件不存在或删除失败不抛出。
     */
    public void deleteQuietly(FileRecord record) {
        if (record == null || record.getId() == null) {
            return;
        }
        if (record.getStoragePath() != null && !record.getStoragePath().isBlank()) {
            try {
                Files.deleteIfExists(Paths.get(record.getStoragePath()));
            } catch (IOException e) {
                log.warn("临时文件删除失败 id={} err={}", record.getId(), e.getMessage());
            }
        }
        FileRecord update = new FileRecord();
        update.setId(record.getId());
        update.setStatus("DELETED");
        fileRecordMapper.updateById(update);
    }

    public static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "unnamed";
        }
        String value = name.replace("/", "").replace("\\", "").trim();
        if (value.length() > 255) {
            value = value.substring(value.length() - 255);
        }
        return value;
    }

    private String extensionOf(String fileName) {
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(index).toLowerCase();
    }

    /** 供解析结果等内部文本文件使用：写入上传目录下指定子目录并返回绝对路径。 */
    public String writeInternalFile(String subDir, String fileName, String text) {
        Path dir = Paths.get(properties.getStorage().getUploadDir(), subDir);
        Path target = dir.resolve(fileName);
        try {
            Files.createDirectories(dir);
            Files.write(target, text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL, "文件保存失败");
        }
        return target.toAbsolutePath().toString();
    }

    public String readInternalFile(String absolutePath) {
        try {
            return new String(Files.readAllBytes(Paths.get(absolutePath)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL, "文件读取失败");
        }
    }
}
