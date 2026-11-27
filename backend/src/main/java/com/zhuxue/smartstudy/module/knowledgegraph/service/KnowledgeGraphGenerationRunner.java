package com.zhuxue.smartstudy.module.knowledgegraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.gateway.AiCallType;
import com.zhuxue.smartstudy.ai.guard.AiInputGuard;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.ai.provider.image.ImageGenerationClient;
import com.zhuxue.smartstudy.audit.service.AiAuditService;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.zhuxue.smartstudy.infra.storage.service.FileStorageService;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlan;
import com.zhuxue.smartstudy.module.knowledgegraph.entity.KnowledgeGraphImage;
import com.zhuxue.smartstudy.module.knowledgegraph.entity.KnowledgeGraphTask;
import com.zhuxue.smartstudy.module.knowledgegraph.mapper.KnowledgeGraphImageMapper;
import com.zhuxue.smartstudy.module.knowledgegraph.mapper.KnowledgeGraphTaskMapper;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 知识图解图片生成 Runner（V2.11 M5 第二步）。
 * 由 KnowledgeGraphService 在事务提交后触发，串行逐张调用真实图像生成接口：
 * 每张图片独立落库（RUNNING→DONE/FAILED），全部完成后自动合成 PDF。
 * 刷新恢复：进度全部来自 knowledge_graph_image 行状态，页面重新查询即可恢复展示。
 * <p>
 * 安全检查（数据/模型安全）：
 * 1. 每张图片调用前再次检查提示词，被拦截时不发起调用；
 * 2. 模型返回的文件先校验类型、大小与实际可解码性，再进入存储与 PDF 合成；
 * 3. 生成前核对图片提示词所属方案版本与当前确认版本一致。
 */
@Component
public class KnowledgeGraphGenerationRunner {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphGenerationRunner.class);

    /** 单张图片生成/下载超时（秒）：图像生成耗时显著高于文本，复杂教学图可能超过 120 秒 */
    private static final int IMAGE_TIMEOUT_SECONDS = 180;

    private static final String IMAGE_SIZE = "1024x1024";

    /** 允许的图片 MIME 类型（与解码校验配合，防止改扩展名绕过） */
    private static final Set<String> ALLOWED_IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/webp");
    private static final long MAX_IMAGE_BYTES = 20L * 1024 * 1024;
    private static final long MIN_IMAGE_BYTES = 1024L;

    private final KnowledgeGraphTaskMapper taskMapper;
    private final KnowledgeGraphImageMapper imageMapper;
    private final LlmModelMapper llmModelMapper;
    private final ImageGenerationClient imageGenerationClient;
    private final FileStorageService fileStorageService;
    private final KnowledgeGraphPdfService pdfService;
    private final AiAuditService auditService;
    private final ObjectMapper objectMapper;
    private final com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper knowledgeMapper;
    private final AiInputGuard aiInputGuard;
    private final AiSecurityTraceService securityTraceService;
    private final SecurityEventService securityEventService;

    public KnowledgeGraphGenerationRunner(KnowledgeGraphTaskMapper taskMapper,
                                         KnowledgeGraphImageMapper imageMapper,
                                         LlmModelMapper llmModelMapper,
                                         ImageGenerationClient imageGenerationClient,
                                         FileStorageService fileStorageService,
                                         KnowledgeGraphPdfService pdfService,
                                         AiAuditService auditService,
                                         ObjectMapper objectMapper,
                                         com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper knowledgeMapper,
                                         AiInputGuard aiInputGuard,
                                         AiSecurityTraceService securityTraceService,
                                         SecurityEventService securityEventService) {
        this.taskMapper = taskMapper;
        this.imageMapper = imageMapper;
        this.llmModelMapper = llmModelMapper;
        this.imageGenerationClient = imageGenerationClient;
        this.fileStorageService = fileStorageService;
        this.pdfService = pdfService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.aiInputGuard = aiInputGuard;
        this.securityTraceService = securityTraceService;
        this.securityEventService = securityEventService;
    }

    @Async("knowledgeGraphExecutor")
    public void executeTask(Long taskId) {
        try {
            doExecute(taskId);
        } catch (Exception e) {
            // 兜底：任何未预期异常都把任务置为 FAILED，避免永远卡在 GENERATING
            log.error("知识图解生成任务异常 taskId={}", taskId, e);
            KnowledgeGraphTask task = taskMapper.selectById(taskId);
            if (task != null && !"PUBLISHED".equals(task.getPublishStatus())) {
                task.setStatus("FAILED");
                task.setErrorMsg(truncate("生成任务异常：" + e.getMessage(), 480));
                taskMapper.updateById(task);
            }
        }
    }

    private void doExecute(Long taskId) {
        KnowledgeGraphTask task = taskMapper.selectById(taskId);
        if (task == null || "PUBLISHED".equals(task.getPublishStatus())) {
            return;
        }
        List<KnowledgeGraphImage> images = imageMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphImage>()
                .eq(KnowledgeGraphImage::getTaskId, taskId)
                .orderByAsc(KnowledgeGraphImage::getSeq));
        if (images.isEmpty()) {
            updateTaskStatus(task, "FAILED", "无可生成的图片，请重新生成内容方案");
            return;
        }
        // 方案版本核对：只生成属于当前已确认方案的图片，避免旧提示词继续调用图片服务
        if (task.getConfirmedPlanVersion() == null || task.getPlanVersion() == null
                || !task.getConfirmedPlanVersion().equals(task.getPlanVersion())) {
            failAll(task, images, "方案版本已变化，请重新确认方案后再生成图片");
            return;
        }
        // 任务置为生成中（单张重试场景下任务可能是 PARTIAL/FAILED，进入即恢复 GENERATING）
        // 注意：MyBatis-Plus updateById 不更新 null 字段，清空错误信息必须用空串
        task.setStatus("GENERATING");
        task.setErrorMsg("");
        taskMapper.updateById(task);

        // 图像模型配置前置校验：停用/非 IMAGE 场景时全部图片直接失败并如实记录原因
        LlmModel imageModel = task.getImageModelId() == null ? null : llmModelMapper.selectById(task.getImageModelId());
        if (imageModel == null || imageModel.getEnabled() == null || imageModel.getEnabled() != 1) {
            failAll(task, images, "图像生成模型不可用（可能已被停用或删除），请联系管理员");
            return;
        }

        for (KnowledgeGraphImage image : images) {
            if ("DONE".equals(image.getStatus())) {
                continue;
            }
            if (image.getPlanVersion() == null
                    || !image.getPlanVersion().equals(task.getConfirmedPlanVersion())) {
                image.setStatus("FAILED");
                image.setErrorMsg("图片提示词版本与已确认方案不一致，请重新确认方案");
                imageMapper.updateById(image);
                continue;
            }
            image.setStatus("RUNNING");
            image.setErrorMsg("");
            imageMapper.updateById(image);
            generateOne(task, imageModel, image);
            // 已完成数量实时回写，支持"正在生成第 X 张，共 N 张"进度展示
            Long done = imageMapper.selectCount(new LambdaQueryWrapper<KnowledgeGraphImage>()
                    .eq(KnowledgeGraphImage::getTaskId, taskId)
                    .eq(KnowledgeGraphImage::getStatus, "DONE"));
            KnowledgeGraphTask fresh = taskMapper.selectById(taskId);
            if (fresh == null) {
                return;
            }
            fresh.setDoneImageCount(done.intValue());
            taskMapper.updateById(fresh);
        }

        finish(taskId);
    }

    /** 生成单张图片：提示词检查 → 模型调用 → 文件校验 → 存储，全过程记录真实检查节点 */
    private void generateOne(KnowledgeGraphTask task, LlmModel imageModel, KnowledgeGraphImage image) {
        AiSecurityTrace trace = AiSecurityTrace.open(image.getSeq());
        long start = System.currentTimeMillis();
        try {
            // 模型安全：调用前再次检查提示词（覆盖重试路径），被拦截则不发起图片调用
            aiInputGuard.checkImagePrompt(image.getPrompt());
            ImageGenerationClient.GeneratedImage generated = imageGenerationClient.generate(
                    imageModel.getBaseUrl(), imageModel.getApiKey(), imageModel.getModelId(),
                    image.getPrompt(), IMAGE_SIZE, IMAGE_TIMEOUT_SECONDS);
            AiSecurityTrace.pass("AI_CALL", "图片模型调用",
                    "图片服务已返回（耗时 " + (System.currentTimeMillis() - start) + "ms）");
            // 模型安全：返回文件先校验类型、大小与可解码性，再进入存储与 PDF 合成
            validateImageFile(generated);
            AiSecurityTrace.pass("IMAGE_FILE", "图片文件校验", "文件类型、大小与可解码性均通过");
            FileRecord record = fileStorageService.storePermanent(
                    generated.imageBytes(),
                    "kg-" + task.getId() + "-" + image.getSeq() + ".png",
                    generated.mimeType(),
                    "knowledgegraph",
                    task.getTeacherId());
            image.setStatus("DONE");
            image.setImageUrl("fr:" + record.getId());
            image.setErrorMsg("");
            image.setSecurityEventId(null);
            imageMapper.updateById(image);
            auditService.record(AiCallType.IMAGE_GENERATE, null,
                    imageModel.getProvider(), imageModel.getModelId(),
                    truncate(image.getPrompt(), 1900),
                    "file:" + record.getId(),
                    "SUCCESS", null, (int) (System.currentTimeMillis() - start));
        } catch (BusinessException e) {
            // 提示词拦截 / 输出校验失败：真实事件已在抛出前记录
            image.setStatus("FAILED");
            image.setErrorMsg(truncate(e.getMessage(), 480));
            image.setSecurityEventId(e.getEventId());
            imageMapper.updateById(image);
            auditService.record(AiCallType.IMAGE_GENERATE, null,
                    imageModel.getProvider(), imageModel.getModelId(),
                    truncate(image.getPrompt(), 1900),
                    truncate(e.getMessage(), 480),
                    "BLOCKED", e.getErrorCode().name(), (int) (System.currentTimeMillis() - start));
            log.warn("知识图解图片未生成 taskId={} seq={} code={} reason={}",
                    task.getId(), image.getSeq(), e.getErrorCode().name(), e.getMessage());
        } catch (ImageGenerationClient.CallFailure e) {
            boolean timeout = e.isTimeout();
            Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                    "AI_CALL_FAILED", timeout ? "AI_CALL_TIMEOUT" : "AI_CALL_ERROR",
                    "MEDIUM", "MANUAL", "FAILED", "KG_TASK", task.getId(),
                    "知识图解第 " + image.getSeq() + " 张图片调用失败："
                            + (timeout ? "请求超时" : "服务不可用，可重试"));
            AiSecurityTrace.failed("AI_CALL", "图片模型调用",
                    timeout ? "AI_CALL_TIMEOUT" : "AI_CALL_ERROR",
                    timeout ? "图片服务调用超时，未返回结果" : "图片服务调用失败，可重试", eventId);
            AiSecurityTrace.skipped("IMAGE_FILE", "图片文件校验");
            image.setStatus("FAILED");
            image.setErrorMsg(truncate(e.getMessage(), 480));
            image.setSecurityEventId(eventId);
            imageMapper.updateById(image);
            auditService.record(AiCallType.IMAGE_GENERATE, null,
                    imageModel.getProvider(), imageModel.getModelId(),
                    truncate(image.getPrompt(), 1900),
                    truncate(e.getMessage(), 480),
                    "FAILED", null, (int) (System.currentTimeMillis() - start));
            log.warn("知识图解图片生成失败 taskId={} seq={} reason={}", task.getId(), image.getSeq(), e.getMessage());
        } catch (Exception e) {
            Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                    "AI_TASK_ITEM_FAILED", "AI_IMAGE_GENERATE_ERROR",
                    "MEDIUM", "MANUAL", "FAILED", "KG_TASK", task.getId(),
                    "知识图解第 " + image.getSeq() + " 张图片生成异常，可重试");
            AiSecurityTrace.failed("AI_CALL", "图片模型调用", "AI_IMAGE_GENERATE_ERROR",
                    "图片生成异常，可重试", eventId);
            image.setStatus("FAILED");
            image.setErrorMsg(truncate(e.getMessage() == null ? "图片生成失败" : e.getMessage(), 480));
            image.setSecurityEventId(eventId);
            imageMapper.updateById(image);
            log.warn("知识图解图片生成异常 taskId={} seq={} err={}", task.getId(), image.getSeq(), e.getMessage());
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_IMAGE,
                    AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /**
     * 图片文件校验：非空、大小合理、MIME 白名单、魔数匹配且能被 ImageIO 实际解码。
     * 校验不通过抛 AI_OUTPUT_INVALID（真实事件带事件编号），不写入存储。
     */
    private void validateImageFile(ImageGenerationClient.GeneratedImage generated) {
        if (generated == null || !generated.hasBytes()) {
            throw imageOutputInvalid("图片服务返回空文件，未进入存储");
        }
        byte[] bytes = generated.imageBytes();
        if (bytes.length < MIN_IMAGE_BYTES || bytes.length > MAX_IMAGE_BYTES) {
            throw imageOutputInvalid("图片文件大小异常（" + bytes.length + " 字节），未进入存储");
        }
        String mime = generated.mimeType();
        if (mime == null || !ALLOWED_IMAGE_TYPES.contains(mime.toLowerCase())) {
            throw imageOutputInvalid("图片文件类型不受支持，未进入存储");
        }
        if ("image/png".equals(mime) && !(bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P')) {
            throw imageOutputInvalid("图片文件头与声明类型不一致，未进入存储");
        }
        if ("image/jpeg".equals(mime) && !(bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8)) {
            throw imageOutputInvalid("图片文件头与声明类型不一致，未进入存储");
        }
        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes)) {
            BufferedImage decoded = ImageIO.read(input);
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                throw imageOutputInvalid("图片文件无法解码，未进入存储");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw imageOutputInvalid("图片文件无法解码，未进入存储");
        }
    }

    private BusinessException imageOutputInvalid(String message) {
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                "AI_OUTPUT_INVALID", "AI_OUTPUT_IMAGE_INVALID", "MEDIUM", "BLOCK", "BLOCKED",
                null, null, message);
        AiSecurityTrace.review("IMAGE_FILE", "图片文件校验", "AI_OUTPUT_IMAGE_INVALID", message);
        return new BusinessException(ErrorCode.AI_OUTPUT_INVALID, message).withEventId(eventId);
    }

    /** 收尾：统计结果、全部成功时合成 PDF */
    private void finish(Long taskId) {
        KnowledgeGraphTask task = taskMapper.selectById(taskId);
        if (task == null || "PUBLISHED".equals(task.getPublishStatus())) {
            return;
        }
        List<KnowledgeGraphImage> images = imageMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphImage>()
                .eq(KnowledgeGraphImage::getTaskId, taskId)
                .orderByAsc(KnowledgeGraphImage::getSeq));
        long failed = images.stream().filter(i -> "FAILED".equals(i.getStatus())).count();
        if (failed > 0) {
            task.setStatus("PARTIAL");
            task.setErrorMsg("有 " + failed + " 张图片生成失败，可对失败图片单独重试");
            taskMapper.updateById(task);
            return;
        }
        // 全部成功：自动合成 PDF
        try {
            KnowledgeGraphPlan plan = KnowledgeGraphPlan.parse(objectMapper, task.getContentPlan());
            List<KnowledgeGraphPdfService.PageContent> pages = new ArrayList<>();
            for (KnowledgeGraphImage image : images) {
                KnowledgeGraphPlan.PlanPage page = plan != null && plan.pages() != null
                        ? plan.pages().stream()
                                .filter(p -> p.seq() != null && p.seq().equals(image.getSeq()))
                                .findFirst().orElse(null)
                        : null;
                pages.add(new KnowledgeGraphPdfService.PageContent(image.getSeq(),
                        page == null ? "" : page.title(),
                        page == null ? "" : page.explain(),
                        readImageBytes(image)));
            }
            byte[] pdf = pdfService.compose(task.getTitle(), resolveKnowledgeNames(task),
                    plan == null ? "" : plan.overview(), pages);
            FileRecord record = fileStorageService.storePermanent(pdf,
                    "knowledge-graph-" + taskId + ".pdf", "application/pdf", "knowledgegraph", task.getTeacherId());
            task.setPdfUrl("fr:" + record.getId());
            task.setStatus("COMPLETED");
            task.setErrorMsg(null);
            taskMapper.updateById(task);
        } catch (Exception e) {
            task.setStatus("PARTIAL");
            task.setErrorMsg(truncate("图片已全部生成，但 PDF 合成失败：" + e.getMessage(), 480));
            taskMapper.updateById(task);
            log.warn("知识图解 PDF 合成失败 taskId={} err={}", taskId, e.getMessage());
        }
    }

    private byte[] readImageBytes(KnowledgeGraphImage image) {
        if (image.getImageUrl() == null || !image.getImageUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.INTERNAL, "图片文件引用缺失");
        }
        long fileRecordId = Long.parseLong(image.getImageUrl().substring(3));
        FileRecord record = fileStorageService.findRecordById(fileRecordId);
        return fileStorageService.readBytes(record);
    }

    /** 解析任务知识点 ID 串为名称（PDF 封面展示用） */
    private String resolveKnowledgeNames(KnowledgeGraphTask task) {
        if (task.getKnowledgeIds() == null || task.getKnowledgeIds().isBlank()) {
            return "";
        }
        List<Long> ids = new ArrayList<>();
        for (String part : task.getKnowledgeIds().split(",")) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignore) {
                // 脏数据忽略
            }
        }
        if (ids.isEmpty()) {
            return "";
        }
        return knowledgeMapper.selectBatchIds(ids).stream()
                .map(k -> k.getName() == null ? "" : k.getName())
                .filter(n -> !n.isEmpty())
                .reduce((a, b) -> a + "、".concat(b))
                .orElse("");
    }

    private void failAll(KnowledgeGraphTask task, List<KnowledgeGraphImage> images, String reason) {
        for (KnowledgeGraphImage image : images) {
            if ("DONE".equals(image.getStatus())) {
                continue;
            }
            image.setStatus("FAILED");
            image.setErrorMsg(truncate(reason, 480));
            imageMapper.updateById(image);
            // 未发起的步骤如实标记「未执行」，不伪造进度
            AiSecurityTrace trace = AiSecurityTrace.open(image.getSeq());
            try {
                AiSecurityTrace.skipped("AI_CALL", "图片模型调用");
                AiSecurityTrace.skipped("IMAGE_FILE", "图片文件校验");
                securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_IMAGE,
                        AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), trace.snapshot());
            } finally {
                AiSecurityTrace.close(trace);
            }
        }
        updateTaskStatus(task, "FAILED", reason);
    }

    private void updateTaskStatus(KnowledgeGraphTask task, String status, String errorMsg) {
        task.setStatus(status);
        task.setErrorMsg(truncate(errorMsg, 480));
        taskMapper.updateById(task);
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }
}
