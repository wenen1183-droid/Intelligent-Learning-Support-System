package com.zhuxue.smartstudy.module.question.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.zhuxue.smartstudy.infra.storage.mapper.FileRecordMapper;
import com.zhuxue.smartstudy.infra.storage.service.FileStorageService;
import com.zhuxue.smartstudy.module.knowledge.entity.Knowledge;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper;
import com.zhuxue.smartstudy.module.question.dto.ImportConfirmRequest;
import com.zhuxue.smartstudy.module.question.dto.ImportConfirmResponse;
import com.zhuxue.smartstudy.module.question.dto.ImportItemDto;
import com.zhuxue.smartstudy.module.question.dto.ImportItemUpdateRequest;
import com.zhuxue.smartstudy.module.question.dto.ImportTaskResponse;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.entity.QuestionImportTask;
import com.zhuxue.smartstudy.module.question.entity.QuestionKnowledge;
import com.zhuxue.smartstudy.module.question.mapper.QuestionImportTaskMapper;
import com.zhuxue.smartstudy.module.question.mapper.QuestionKnowledgeMapper;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.filter.InputSanitizer;
import com.zhuxue.smartstudy.security.ratelimit.SensitiveActionRateLimitGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * docx 题库导入（接口清单 2.4）。
 * 导入任务仅上传教师本人可见；解析结果以 JSON 落盘，确认时批量入库为 ORIGINAL/APPROVED 试题。
 */
@Service
public class QuestionImportService {

    private static final Logger log = LoggerFactory.getLogger(QuestionImportService.class);

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "SINGLE_CHOICE", "MULTIPLE_CHOICE", "TRUE_FALSE", "FILL_BLANK",
            "SHORT_ANSWER", "READING_COMPREHENSION", "TRANSLATION");

    private static final String DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    /** 导入安全检查节点：文件校验 → 文档解析 → 内容检查 → 教师预览 → 确认入库 */
    private static final List<AiSecurityTraceService.NodeDef> IMPORT_NODES = List.of(
            new AiSecurityTraceService.NodeDef("FILE", "文件校验"),
            new AiSecurityTraceService.NodeDef("PARSE", "文档解析"),
            new AiSecurityTraceService.NodeDef("CONTENT", "内容检查"),
            new AiSecurityTraceService.NodeDef("PREVIEW", "教师预览"),
            new AiSecurityTraceService.NodeDef("CONFIRM", "确认入库"));

    private final QuestionImportTaskMapper taskMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final FileRecordMapper fileRecordMapper;
    private final FileStorageService fileStorageService;
    private final DocxQuestionParser parser;
    private final DocxSecurityValidator docxSecurityValidator;
    private final InputSanitizer inputSanitizer;
    private final ObjectMapper objectMapper;
    private final AiSecurityTraceService securityTraceService;
    private final SecurityEventService securityEventService;
    private final SensitiveActionRateLimitGuard sensitiveActionRateLimitGuard;

    public QuestionImportService(QuestionImportTaskMapper taskMapper,
                                 QuestionMapper questionMapper,
                                 QuestionKnowledgeMapper questionKnowledgeMapper,
                                 KnowledgeMapper knowledgeMapper,
                                 FileRecordMapper fileRecordMapper,
                                 FileStorageService fileStorageService,
                                 DocxQuestionParser parser,
                                 DocxSecurityValidator docxSecurityValidator,
                                 InputSanitizer inputSanitizer,
                                 ObjectMapper objectMapper,
                                 AiSecurityTraceService securityTraceService,
                                 SecurityEventService securityEventService,
                                 SensitiveActionRateLimitGuard sensitiveActionRateLimitGuard) {
        this.taskMapper = taskMapper;
        this.questionMapper = questionMapper;
        this.questionKnowledgeMapper = questionKnowledgeMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.fileRecordMapper = fileRecordMapper;
        this.fileStorageService = fileStorageService;
        this.parser = parser;
        this.docxSecurityValidator = docxSecurityValidator;
        this.inputSanitizer = inputSanitizer;
        this.objectMapper = objectMapper;
        this.securityTraceService = securityTraceService;
        this.securityEventService = securityEventService;
        this.sensitiveActionRateLimitGuard = sensitiveActionRateLimitGuard;
    }

    /**
     * 上传并同步解析（解析耗时须 ≤15 秒，见规格 4.7）。解析失败也返回 taskId，由前端轮询状态。
     * <p>
     * 应用安全：先做 DOCX 容器/OOXML 结构检查（宏、ZIP 炸弹、XXE、外部关系），通过后才交给 POI；
     * 数据安全：解析完成后立即删除临时 docx，只保留解析结果 JSON。
     */
    public ImportTaskResponse upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请上传 docx 文件");
        }
        sensitiveActionRateLimitGuard.acquire("UPLOAD_DOCX",
                SensitiveActionRateLimitGuard.UPLOAD_PER_MINUTE);
        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.toLowerCase().endsWith(".docx")) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "仅支持 .docx 文件");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文件读取失败");
        }
        // 解析前拒绝：扩展名之外再校验实际容器与 OOXML 结构（伪装 docx 在此终止）
        DocxSecurityValidator.Stats stats = docxSecurityValidator.validate(content);
        String mime = file.getContentType();
        if (mime == null || !DOCX_MIME.equalsIgnoreCase(mime)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "文件类型不支持，仅接受 docx");
        }

        FileRecord record = fileStorageService.store(content, originalName, file.getContentType(), "QUESTION_IMPORT");

        QuestionImportTask task = new QuestionImportTask();
        task.setUploaderId(SecurityUtils.currentUserId());
        task.setFileId(record.getId());
        task.setStatus("PARSING");
        taskMapper.insert(task);
        securityTraceService.initNodes(AiSecurityTraceService.SCENE_DOCX_IMPORT,
                AiSecurityTraceService.SUBJECT_QUESTION_IMPORT, task.getId(), 0, IMPORT_NODES);

        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.pass("FILE", "文件校验",
                    "DOCX 容器结构通过检查（" + stats.entries() + " 个条目，解压后 "
                            + stats.totalBytes() + " 字节），未发现宏/外部实体/外部关系");
            try {
                List<ImportItemDto> items = parser.parse(content);
                String path = fileStorageService.writeInternalFile("parse", task.getId() + ".json",
                        objectMapper.writeValueAsString(items));
                task.setStatus("PARSED");
                task.setParsedResultPath(path);
                task.setQuestionCount(items.size());
                AiSecurityTrace.pass("PARSE", "文档解析",
                        "解析出 " + items.size() + " 道题目，结果仅教师本人可预览");
                long blocked = items.stream().filter(ImportItemDto::blocked).count();
                if (blocked > 0) {
                    Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                            "AI_INPUT_BLOCKED", "DOCX_INPUT_INJECTION", "HIGH", "BLOCK", "BLOCKED",
                            "QUESTION_IMPORT", task.getId(),
                            "导入文档中 " + blocked + " 道题命中提示注入特征，已禁止进入 AI 与入库");
                    AiSecurityTrace.blocked("CONTENT", "内容检查", "DOCX_INPUT_INJECTION",
                            blocked + " 道题目命中提示注入特征，已禁止进入 AI 与直接入库", eventId);
                    AiSecurityTrace.skipped("PREVIEW", "教师预览");
                    AiSecurityTrace.skipped("CONFIRM", "确认入库");
                } else {
                    AiSecurityTrace.pass("CONTENT", "内容检查", "全部题目通过提示注入检查");
                }
            } catch (BusinessException e) {
                task.setStatus("FAILED");
                task.setErrorMsg(e.getMessage());
                AiSecurityTrace.failed("PARSE", "文档解析", "DOCX_PARSE_FAILED", e.getMessage(), null);
                AiSecurityTrace.skipped("CONTENT", "内容检查");
                AiSecurityTrace.skipped("PREVIEW", "教师预览");
                AiSecurityTrace.skipped("CONFIRM", "确认入库");
            } catch (Exception e) {
                log.warn("docx 解析失败 taskId={} err={}", task.getId(), e.getMessage());
                task.setStatus("FAILED");
                task.setErrorMsg("文档解析失败，请检查文件是否损坏或格式是否正确");
                AiSecurityTrace.failed("PARSE", "文档解析", "DOCX_PARSE_FAILED",
                        "文档解析失败，请检查文件是否损坏或格式是否正确", null);
                AiSecurityTrace.skipped("CONTENT", "内容检查");
                AiSecurityTrace.skipped("PREVIEW", "教师预览");
                AiSecurityTrace.skipped("CONFIRM", "确认入库");
            }
            task.setFinishedAt(LocalDateTime.now());
            taskMapper.updateById(task);
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_DOCX_IMPORT,
                    AiSecurityTraceService.SUBJECT_QUESTION_IMPORT, task.getId(), trace.snapshot());
            AiSecurityTrace.close(trace);
            // 解析完成后原始 docx 已无保留价值，立即删除磁盘文件并标记 DELETED（解析结果 JSON 保留）
            fileStorageService.deleteQuietly(record);
        }
        return toResponse(task, record.getOriginalName());
    }

    public ImportTaskResponse status(Long taskId) {
        QuestionImportTask task = requireOwnedTask(taskId);
        FileRecord record = fileRecordMapper.selectById(task.getFileId());
        return toResponse(task, record == null ? null : record.getOriginalName());
    }

    public PageResult<ImportItemDto> preview(Long taskId, int page, int size) {
        QuestionImportTask task = requireOwnedTask(taskId);
        if (!"PARSED".equals(task.getStatus()) && !"CONFIRMED".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "解析尚未完成，暂不可预览");
        }
        List<ImportItemDto> items = loadItems(task);
        int from = Math.min((page - 1) * size, items.size());
        int to = Math.min(from + size, items.size());
        recordImportNode(task.getId(), "PREVIEW", "教师预览", AiSecurityTrace.Status.PASS,
                null, "教师已预览 " + items.size() + " 道解析结果（仅上传教师本人可见）", null);
        return new PageResult<>(items.subList(from, to), items.size(), page, size);
    }

    /**
     * 教师修正单题；修正后重新检测提示注入特征。
     */
    public void updateItem(Long taskId, int itemNo, ImportItemUpdateRequest request) {
        QuestionImportTask task = requireOwnedTask(taskId);
        if (!"PARSED".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "任务已确认或未完成解析，不可修正");
        }
        if (!ALLOWED_TYPES.contains(request.questionType())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "题型不合法");
        }
        validateKnowledgeIds(request.knowledgeIds());

        List<ImportItemDto> items = new ArrayList<>(loadItems(task));
        int index = indexOfItem(items, itemNo);
        ImportItemDto origin = items.get(index);

        String text = joinForGuard(request.stem(), request.answer(), request.options());
        boolean blocked = inputSanitizer.containsInjectionPayload(text);
        List<String> warnings = new ArrayList<>(origin.warnings() == null ? List.of() : origin.warnings());
        warnings.removeIf(w -> w.contains("提示注入"));
        if (blocked) {
            warnings.add("命中提示注入特征，禁止进入 AI 与直接入库");
        }
        if (request.answer() == null || request.answer().isBlank()) {
            warnings.add("参考答案为空，请补充");
        }

        ImportItemDto updated = new ImportItemDto(origin.itemNo(), request.questionType(),
                request.stem().trim(), request.options() == null ? List.of() : request.options(),
                request.answer(), request.difficulty(), origin.rawText(), blocked, warnings,
                request.knowledgeIds() == null ? List.of() : request.knowledgeIds());
        items.set(index, updated);
        saveItems(task, items);
    }

    /**
     * 确认入库：被标记 blocked 的题目禁止入库，须由教师先修正。
     */
    @Transactional
    public ImportConfirmResponse confirm(Long taskId, ImportConfirmRequest request) {
        QuestionImportTask task = requireOwnedTask(taskId);
        if (!"PARSED".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "任务已确认或未完成解析");
        }
        List<ImportItemDto> items = loadItems(task);
        Map<Integer, ImportItemDto> byNo = new HashMap<>();
        for (ImportItemDto item : items) {
            byNo.put(item.itemNo(), item);
        }
        List<Integer> missing = request.itemNos().stream().filter(no -> !byNo.containsKey(no)).toList();
        if (!missing.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "题目序号不存在: " + missing);
        }
        List<Integer> blockedNos = request.itemNos().stream()
                .map(byNo::get)
                .filter(ImportItemDto::blocked)
                .map(ImportItemDto::itemNo)
                .toList();
        if (!blockedNos.isEmpty()) {
            Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                    "AI_INPUT_BLOCKED", "DOCX_INPUT_INJECTION", "HIGH", "BLOCK", "BLOCKED",
                    "QUESTION_IMPORT", task.getId(),
                    "确认入库被拒绝：" + blockedNos.size() + " 道题命中提示注入特征，未写入题库");
            recordImportNode(task.getId(), "CONFIRM", "确认入库", AiSecurityTrace.Status.BLOCKED,
                    "DOCX_INPUT_INJECTION",
                    "以下题目命中提示注入特征，已拒绝入库：" + blockedNos, eventId);
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "以下题目命中提示注入特征，请先修正后再入库: " + blockedNos);
        }

        List<Long> createdIds = new ArrayList<>();
        for (Integer itemNo : new LinkedHashSet<>(request.itemNos())) {
            ImportItemDto item = byNo.get(itemNo);
            validateKnowledgeIds(item.knowledgeIds());
            Question question = new Question();
            question.setSubject(subjectOf(item));
            question.setQuestionType(item.questionType());
            question.setStem(item.stem());
            question.setOptionsJson(writeJson(item.options()));
            question.setAnswer(item.answer());
            question.setDifficulty(item.difficulty() == null ? 3 : item.difficulty());
            question.setSourceType("ORIGINAL");
            question.setReviewStatus("APPROVED");
            question.setStatus(1);
            question.setCreatedBy(SecurityUtils.currentUserId());
            question.setVisibility("PRIVATE");
            questionMapper.insert(question);
            bindKnowledge(question.getId(), item.knowledgeIds());
            createdIds.add(question.getId());
        }

        task.setStatus("CONFIRMED");
        task.setQuestionCount(createdIds.size());
        task.setFinishedAt(LocalDateTime.now());
        taskMapper.updateById(task);
        recordImportNode(task.getId(), "CONFIRM", "确认入库", AiSecurityTrace.Status.PASS,
                null, "教师确认入库 " + createdIds.size() + " 道题；命中风险特征的题目未写入题库", null);
        return new ImportConfirmResponse(createdIds);
    }

    // ---------- 内部 ----------

    private QuestionImportTask requireOwnedTask(Long taskId) {
        QuestionImportTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "导入任务不存在");
        }
        if (!Objects.equals(task.getUploaderId(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅上传教师本人可访问该导入任务");
        }
        return task;
    }

    private ImportTaskResponse toResponse(QuestionImportTask task, String fileName) {
        return new ImportTaskResponse(task.getId(), task.getStatus(), fileName, task.getQuestionCount(),
                task.getErrorMsg(), task.getCreatedAt(), task.getFinishedAt(),
                securityTraceService.list(AiSecurityTraceService.SCENE_DOCX_IMPORT,
                        AiSecurityTraceService.SUBJECT_QUESTION_IMPORT, task.getId()));
    }

    /** 记录单个导入检查节点（真实执行结果） */
    private void recordImportNode(Long taskId, String code, String name, AiSecurityTrace.Status status,
                                  String ruleCode, String summary, Long eventId) {
        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.record(code, name, status, ruleCode, summary, eventId, 0);
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_DOCX_IMPORT,
                    AiSecurityTraceService.SUBJECT_QUESTION_IMPORT, taskId, trace.snapshot());
        } finally {
            AiSecurityTrace.close(trace);
        }
    }

    private List<ImportItemDto> loadItems(QuestionImportTask task) {
        if (task.getParsedResultPath() == null) {
            return List.of();
        }
        String json = fileStorageService.readInternalFile(task.getParsedResultPath());
        try {
            return objectMapper.readValue(json, new TypeReference<List<ImportItemDto>>() {
            });
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "解析结果读取失败");
        }
    }

    private void saveItems(QuestionImportTask task, List<ImportItemDto> items) {
        if (task.getParsedResultPath() == null) {
            throw new BusinessException(ErrorCode.INTERNAL, "解析结果路径缺失");
        }
        try {
            String path = fileStorageService.writeInternalFile("parse", task.getId() + ".json",
                    objectMapper.writeValueAsString(items));
            QuestionImportTask update = new QuestionImportTask();
            update.setId(task.getId());
            update.setParsedResultPath(path);
            taskMapper.updateById(update);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "解析结果保存失败");
        }
    }

    private int indexOfItem(List<ImportItemDto> items, int itemNo) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).itemNo() == itemNo) {
                return i;
            }
        }
        throw new BusinessException(ErrorCode.NOT_FOUND, "题目序号不存在");
    }

    private String joinForGuard(String stem, String answer, List<OptionDto> options) {
        StringBuilder builder = new StringBuilder();
        builder.append(stem == null ? "" : stem).append('\n').append(answer == null ? "" : answer);
        if (options != null) {
            for (OptionDto option : options) {
                builder.append('\n').append(option.key()).append(' ').append(option.content());
            }
        }
        return builder.toString();
    }

    /** 导入题目默认学科取教师填写的首个知识点学科；未绑定知识点时为「未分类」。 */
    private String subjectOf(ImportItemDto item) {
        if (item.knowledgeIds() == null || item.knowledgeIds().isEmpty()) {
            return "未分类";
        }
        Knowledge knowledge = knowledgeMapper.selectById(item.knowledgeIds().get(0));
        return knowledge == null || knowledge.getSubject() == null ? "未分类" : knowledge.getSubject();
    }

    private void validateKnowledgeIds(List<Long> knowledgeIds) {
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            return;
        }
        List<Long> distinct = knowledgeIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return;
        }
        long exists = knowledgeMapper.selectCount(new LambdaQueryWrapper<Knowledge>()
                .in(Knowledge::getId, distinct)
                .eq(Knowledge::getStatus, 1));
        if (exists != distinct.size()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识点不存在或已停用");
        }
    }

    private void bindKnowledge(Long questionId, List<Long> knowledgeIds) {
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            return;
        }
        int index = 0;
        for (Long knowledgeId : knowledgeIds.stream().filter(Objects::nonNull).distinct().toList()) {
            QuestionKnowledge relation = new QuestionKnowledge();
            relation.setQuestionId(questionId);
            relation.setKnowledgeId(knowledgeId);
            relation.setIsPrimary(index == 0 ? 1 : 0);
            questionKnowledgeMapper.insert(relation);
            index++;
        }
    }

    private String writeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "数据序列化失败");
        }
    }
}
