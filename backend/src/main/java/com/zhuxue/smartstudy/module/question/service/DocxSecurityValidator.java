package com.zhuxue.smartstudy.module.question.service;

import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * DOCX 容器与 OOXML 结构安全检查（应用安全 / 文件上传）。
 * <p>
 * 在交给 POI 解析之前执行：限制压缩条目数、单条与总解压体积，拒绝宏、
 * 路径穿越、外部实体（XXE）与外部关系（远程模板/远程图片）。
 * 检查失败抛 {@link ErrorCode#DOCX_REJECTED} 并记录真实安全事件；
 * 文件不会写入题库，也不会进入解析。
 */
@Component
public class DocxSecurityValidator {

    private static final int MAX_ENTRIES = 2000;
    private static final long MAX_ENTRY_BYTES = 20L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 50L * 1024 * 1024;
    /** 扫描 XML 文本的上限（防止对超大 XML 做正则扫描） */
    private static final int MAX_XML_SCAN_BYTES = 2 * 1024 * 1024;

    private static final Pattern DTD_OR_ENTITY =
            Pattern.compile("<!\\s*(DOCTYPE|ENTITY)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXTERNAL_TARGET =
            Pattern.compile("TargetMode\\s*=\\s*[\"']External[\"']", Pattern.CASE_INSENSITIVE);

    private static final String CONTENT_TYPES = "[content_types].xml";
    private static final String DOCUMENT_XML = "word/document.xml";

    private final SecurityEventService securityEventService;

    public DocxSecurityValidator(SecurityEventService securityEventService) {
        this.securityEventService = securityEventService;
    }

    /** 校验通过返回文件统计信息（条目数与解压后总字节数） */
    public Stats validate(byte[] content) {
        if (content == null || content.length < 4
                || content[0] != 0x50 || content[1] != 0x4B
                || content[2] != 0x03 || content[3] != 0x04) {
            throw reject("DOCX_CONTAINER_INVALID", "文件内容不是有效的 docx（ZIP）容器");
        }
        int entries = 0;
        long totalBytes = 0;
        Set<String> names = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String rawName = entry.getName();
                if (rawName == null || rawName.isBlank()) {
                    throw reject("DOCX_ENTRY_INVALID", "docx 内含非法条目");
                }
                String name = rawName.replace('\\', '/');
                String lower = name.toLowerCase(Locale.ROOT);
                if (name.startsWith("/") || name.contains("../") || lower.contains("vbaproject.bin")) {
                    throw reject("DOCX_MACRO_OR_TRAVERSAL",
                            lower.contains("vbaproject") ? "docx 内含宏，已拒绝" : "docx 条目路径非法");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                entries++;
                if (entries > MAX_ENTRIES) {
                    throw reject("DOCX_ZIP_BOMB", "docx 条目数量超过上限，已拒绝");
                }
                names.add(lower);
                byte[] data = readLimited(zip, MAX_ENTRY_BYTES);
                totalBytes += data.length;
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw reject("DOCX_ZIP_BOMB", "docx 解压后体积超过上限，已拒绝");
                }
                if (lower.endsWith(".xml") || lower.endsWith(".rels")) {
                    inspectXml(lower, data);
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw reject("DOCX_CONTAINER_INVALID", "docx 文件无法读取或已损坏");
        }
        if (!names.contains(CONTENT_TYPES) || !names.contains(DOCUMENT_XML)) {
            throw reject("DOCX_STRUCTURE_INVALID", "docx 缺少必要的 OOXML 结构，已拒绝");
        }
        return new Stats(entries, totalBytes);
    }

    /** XML 内容检查：拒绝 DTD/实体声明（XXE）与外部关系（远程资源） */
    private void inspectXml(String entryName, byte[] data) {
        if (data.length == 0 || data.length > MAX_XML_SCAN_BYTES) {
            return;
        }
        String text = new String(data, StandardCharsets.UTF_8);
        if (DTD_OR_ENTITY.matcher(text).find()) {
            throw reject("DOCX_EXTERNAL_ENTITY", "docx 含外部实体声明，已拒绝解析");
        }
        if (entryName.endsWith(".rels") && EXTERNAL_TARGET.matcher(text).find()) {
            throw reject("DOCX_EXTERNAL_RELATIONSHIP", "docx 含外部资源引用，已拒绝解析");
        }
    }

    /** 限制单条解压体积，超出立即拒绝（防御 ZIP 炸弹） */
    private byte[] readLimited(ZipInputStream zip, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = zip.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                throw reject("DOCX_ZIP_BOMB", "docx 单个条目解压后体积超过上限，已拒绝");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** 记录真实安全事件并返回稳定的 DOCX_REJECTED 原因码 */
    private BusinessException reject(String ruleCode, String message) {
        Long eventId = securityEventService.record(SecurityEventService.MODULE_DATA,
                "FILE_REJECTED", ruleCode, "HIGH", "BLOCK", "BLOCKED", null, null,
                "docx 文件未通过安全检查，已在解析前拒绝：" + message);
        return new BusinessException(ErrorCode.DOCX_REJECTED, message).withEventId(eventId);
    }

    public record Stats(int entries, long totalBytes) {
    }
}
