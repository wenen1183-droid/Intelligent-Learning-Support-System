package com.zhuxue.smartstudy.module.question.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.gateway.AiGateway;
import com.zhuxue.smartstudy.ai.gateway.LlmResult;
import com.zhuxue.smartstudy.ai.guard.AiOutputFilter;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.knowledge.entity.Knowledge;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper;
import com.zhuxue.smartstudy.module.paper.entity.PaperQuestion;
import com.zhuxue.smartstudy.module.paper.mapper.PaperQuestionMapper;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewRequest;
import com.zhuxue.smartstudy.module.question.dto.AiDraftOutcome;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewResponse;
import com.zhuxue.smartstudy.module.question.dto.AiGenerateSaveRequest;
import com.zhuxue.smartstudy.module.question.dto.AiQuestionDraft;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.module.question.dto.QuestionDetailResponse;
import com.zhuxue.smartstudy.module.question.dto.QuestionListItem;
import com.zhuxue.smartstudy.module.question.dto.QuestionReviewRequest;
import com.zhuxue.smartstudy.module.question.dto.QuestionSaveRequest;
import com.zhuxue.smartstudy.module.question.dto.VariantGenerateRequest;
import com.zhuxue.smartstudy.module.question.dto.VariantGenerateResponse;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.entity.QuestionKnowledge;
import com.zhuxue.smartstudy.module.question.mapper.QuestionKnowledgeMapper;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.ratelimit.AiRateLimitGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 题库管理（接口清单 2.4）。
 * 变式题一律以 PENDING_REVIEW 落库，未经教师审核不得组卷（原文档 3.1）。
 */
@Service
public class QuestionService {

    private static final Logger log = LoggerFactory.getLogger(QuestionService.class);

    private final QuestionMapper questionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final PaperQuestionMapper paperQuestionMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final AiGateway aiGateway;
    private final ObjectMapper objectMapper;
    private final AiRateLimitGuard aiRateLimitGuard;
    private final AiSecurityTraceService securityTraceService;
    private final SecurityEventService securityEventService;

    public QuestionService(QuestionMapper questionMapper,
                           QuestionKnowledgeMapper questionKnowledgeMapper,
                           PaperQuestionMapper paperQuestionMapper,
                           AssignmentQuestionMapper assignmentQuestionMapper,
                           AnswerRecordMapper answerRecordMapper,
                           KnowledgeMapper knowledgeMapper,
                           AiGateway aiGateway,
                           ObjectMapper objectMapper,
                           AiRateLimitGuard aiRateLimitGuard,
                           AiSecurityTraceService securityTraceService,
                           SecurityEventService securityEventService) {
        this.questionMapper = questionMapper;
        this.questionKnowledgeMapper = questionKnowledgeMapper;
        this.paperQuestionMapper = paperQuestionMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.aiGateway = aiGateway;
        this.objectMapper = objectMapper;
        this.aiRateLimitGuard = aiRateLimitGuard;
        this.securityTraceService = securityTraceService;
        this.securityEventService = securityEventService;
    }

    public PageResult<QuestionListItem> page(int page, int size, String subject, String type,
                                             Integer difficulty, Long knowledgeId,
                                             String keyword, String reviewStatus) {
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<Question>()
                .eq(Question::getStatus, 1);
        if (subject != null && !subject.isBlank()) {
            wrapper.eq(Question::getSubject, subject.trim());
        }
        if (type != null && !type.isBlank()) {
            wrapper.eq(Question::getQuestionType, type.trim());
        }
        if (difficulty != null) {
            wrapper.eq(Question::getDifficulty, difficulty);
        }
        if (reviewStatus != null && !reviewStatus.isBlank()) {
            wrapper.eq(Question::getReviewStatus, reviewStatus.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(Question::getStem, keyword.trim());
        }
        if (knowledgeId != null) {
            List<Long> questionIds = questionKnowledgeMapper
                    .selectList(new LambdaQueryWrapper<QuestionKnowledge>()
                            .eq(QuestionKnowledge::getKnowledgeId, knowledgeId))
                    .stream()
                    .map(QuestionKnowledge::getQuestionId)
                    .distinct()
                    .toList();
            if (questionIds.isEmpty()) {
                return new PageResult<>(List.of(), 0, page, size);
            }
            wrapper.in(Question::getId, questionIds);
        }
        if (!isAdmin()) {
            Long userId = SecurityUtils.currentUserId();
            wrapper.and(w -> w.eq(Question::getCreatedBy, userId)
                    .or().eq(Question::getVisibility, "PUBLIC"));
        }
        wrapper.orderByDesc(Question::getId);

        Page<Question> result = questionMapper.selectPage(new Page<>(page, size), wrapper);
        List<QuestionListItem> list = result.getRecords().stream()
                .map(q -> new QuestionListItem(q.getId(), q.getSubject(), q.getQuestionType(), q.getStem(),
                        q.getDifficulty(), q.getReviewStatus(), q.getSourceType(), q.getCreatedAt(),
                        q.getVisibility()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    @Transactional
    public Long create(QuestionSaveRequest request) {
        validateKnowledgeIds(request.knowledgeIds());
        Question entity = new Question();
        entity.setSubject(request.subject().trim());
        entity.setQuestionType(request.questionType());
        entity.setStem(request.stem());
        entity.setOptionsJson(toOptionsJson(request.options()));
        entity.setAnswer(request.answer());
        entity.setDifficulty(request.difficulty());
        entity.setSourceType("ORIGINAL");
        entity.setReviewStatus("APPROVED");
        entity.setStatus(1);
        entity.setCreatedBy(SecurityUtils.currentUserId());
        entity.setVisibility(request.visibility() == null ? "PRIVATE" : request.visibility());
        questionMapper.insert(entity);
        bindKnowledge(entity.getId(), request.knowledgeIds());
        return entity.getId();
    }

    public QuestionDetailResponse detail(Long id) {
        Question question = requireVisibleQuestion(id);
        return toDetail(question);
    }

    @Transactional
    public void update(Long id, QuestionSaveRequest request) {
        Question existing = requireEditableQuestion(requireQuestion(id));
        if ("VARIANT".equals(existing.getSourceType()) && "PENDING_REVIEW".equals(existing.getReviewStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "待审核变式题请先审核后再修改");
        }
        if (existing.getAnswer() != null && !existing.getAnswer().equals(request.answer())
                && isReferenced(id)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "试题已被组卷/作业引用，不得修改答案");
        }
        validateKnowledgeIds(request.knowledgeIds());

        Question update = new Question();
        update.setId(id);
        update.setSubject(request.subject().trim());
        update.setQuestionType(request.questionType());
        update.setStem(request.stem());
        update.setOptionsJson(toOptionsJson(request.options()));
        update.setAnswer(request.answer());
        update.setDifficulty(request.difficulty());
        update.setVisibility(request.visibility());
        questionMapper.updateById(update);

        questionKnowledgeMapper.delete(new LambdaQueryWrapper<QuestionKnowledge>()
                .eq(QuestionKnowledge::getQuestionId, id));
        bindKnowledge(id, request.knowledgeIds());
    }

    /**
     * 软删除：已被试卷、作业或答题记录引用时拒绝（42201）。
     */
    @Transactional
    public void delete(Long id) {
        requireEditableQuestion(requireQuestion(id));
        if (isReferenced(id)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "试题已被组卷、作业或答题记录引用，无法删除");
        }
        long variants = questionMapper.selectCount(new LambdaQueryWrapper<Question>()
                .eq(Question::getSourceQuestionId, id));
        if (variants > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "存在基于该题的变式题，无法删除");
        }
        Question update = new Question();
        update.setId(id);
        update.setStatus(0);
        questionMapper.updateById(update);
    }

    /**
     * 基于原题生成变式题（AI 经适配层，mock 输出会被过滤并标记 [DEMO-MODE]）。
     */
    @Transactional
    public VariantGenerateResponse createVariants(Long sourceId, VariantGenerateRequest request) {
        Question source = requireEditableQuestion(requireQuestion(sourceId));
        if ("VARIANT".equals(source.getSourceType())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "不能基于变式题再次生成变式");
        }
        aiRateLimitGuard.acquire();

        List<Long> knowledgeIds = request.knowledgeIds() != null && !request.knowledgeIds().isEmpty()
                ? request.knowledgeIds()
                : knowledgeIdsOf(sourceId);
        validateKnowledgeIds(knowledgeIds);
        String knowledgeName = knowledgeIds.isEmpty() ? "" : knowledgeName(knowledgeIds.get(0));

        List<Long> variantIds = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (int i = 0; i < request.count(); i++) {
            LlmResult result = aiGateway.generateVariant(source.getStem(), source.getOptionsJson(),
                    source.getAnswer(), knowledgeName);
            Map<String, Object> parsed = parseAiJson(result.content());

            Question variant = new Question();
            variant.setSubject(source.getSubject());
            variant.setQuestionType(source.getQuestionType());
            variant.setStem(String.valueOf(parsed.getOrDefault("stem", source.getStem())));
            variant.setOptionsJson(writeJson(parsed.get("options")));
            variant.setAnswer(String.valueOf(parsed.getOrDefault("answer", source.getAnswer())));
            variant.setDifficulty(resolveDifficulty(parsed.get("difficulty"),
                    request.difficultyRange() == null ? null : request.difficultyRange().min(),
                    request.difficultyRange() == null ? null : request.difficultyRange().max(),
                    source.getDifficulty(), warnings));
            variant.setSourceType("VARIANT");
            variant.setSourceQuestionId(sourceId);
            variant.setReviewStatus("PENDING_REVIEW");
            variant.setStatus(1);
            variant.setCreatedBy(SecurityUtils.currentUserId());
            variant.setVisibility("PRIVATE");
            variant.setAiWarningsJson(warnings.isEmpty() ? null : writeJson(warnings));
            questionMapper.insert(variant);

            bindKnowledge(variant.getId(), knowledgeIds);
            variantIds.add(variant.getId());
        }
        return new VariantGenerateResponse(variantIds, warnings);
    }

    /**
     * 可视化 AI 出题预览（V2.11 M4）：生成候选题目但**不入库**，
     * 供教师预览、编辑、勾选后经 saveGenerated 确认保存。
     * 与异步出题任务共用 resolveSource / generateOneDraft，行为保持一致。
     */
    public AiGeneratePreviewResponse previewVariants(AiGeneratePreviewRequest request) {
        AiGenerateSource source = resolveSource(request);
        aiRateLimitGuard.acquire();

        Integer rangeMin = request.difficultyRange() == null ? null : request.difficultyRange().min();
        Integer rangeMax = request.difficultyRange() == null ? null : request.difficultyRange().max();

        List<AiQuestionDraft> drafts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<AiSecurityCheckView> securityChecks = new ArrayList<>();
        boolean demoMode = false;

        for (int i = 0; i < request.count(); i++) {
            // 同步接口逐题记录真实检查轨迹，响应返回给当前页面展示「查看处理记录」
            AiSecurityTrace trace = AiSecurityTrace.open(i + 1);
            try {
                AiDraftOutcome outcome = generateOneDraft(source, request.modelId(), rangeMin, rangeMax, warnings);
                demoMode = demoMode || outcome.demo();
                drafts.add(outcome.draft());
            } catch (BusinessException e) {
                warnings.add("第 " + (i + 1) + " 题生成失败：" + e.getMessage());
            } finally {
                securityChecks.addAll(securityTraceService.toViews(
                        AiSecurityTraceService.SCENE_QUESTION_GEN, trace.snapshot()));
                AiSecurityTrace.close(trace);
            }
        }
        return new AiGeneratePreviewResponse(drafts, warnings, demoMode, securityChecks);
    }

    /** 出题母题解析结果（同步预览与异步出题任务共用） */
    public record AiGenerateSource(
            String subject,
            String questionType,
            String stem,
            String optionsJson,
            String answer,
            Integer fallbackDifficulty,
            String knowledgeName
    ) {
    }

    /**
     * 解析母题（含权限校验、变式题限制与知识点校验）：不触发模型调用与限流，
     * 供同步预览与异步任务创建时校验。
     */
    public AiGenerateSource resolveSource(AiGeneratePreviewRequest request) {
        if (request.sourceQuestionId() != null) {
            Question source = requireVisibleQuestion(request.sourceQuestionId());
            return buildSource(request, source);
        }
        return buildSource(request, null);
    }

    /**
     * 异步任务线程专用：母题已在创建时完成权限校验并冻结进任务快照，
     * 此处只读取题目内容（不依赖登录上下文，避免 SecurityContext 在异步线程为空）。
     */
    public AiGenerateSource resolveSourceForTask(AiGeneratePreviewRequest request) {
        if (request.sourceQuestionId() != null) {
            Question source = questionMapper.selectById(request.sourceQuestionId());
            if (source == null || source.getStatus() == null || source.getStatus() != 1) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "母题不存在或已删除，请重新选择母题");
            }
            return buildSource(request, source);
        }
        return buildSource(request, null);
    }

    private AiGenerateSource buildSource(AiGeneratePreviewRequest request, Question source) {
        String subject;
        String questionType;
        String stem;
        String optionsJson;
        String answer;
        Integer fallbackDifficulty;

        if (source != null) {
            if ("VARIANT".equals(source.getSourceType())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "不能基于变式题再次生成变式");
            }
            subject = source.getSubject();
            questionType = source.getQuestionType();
            stem = source.getStem();
            optionsJson = source.getOptionsJson();
            answer = source.getAnswer();
            fallbackDifficulty = source.getDifficulty();
        } else if (request.source() != null) {
            subject = request.source().subject().trim();
            questionType = request.source().questionType();
            stem = request.source().stem();
            optionsJson = toOptionsJson(request.source().options());
            answer = request.source().answer();
            fallbackDifficulty = 3;
        } else {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "母题不能为空：请选择题库母题或手动输入母题");
        }

        List<Long> knowledgeIds = request.knowledgeIds() != null && !request.knowledgeIds().isEmpty()
                ? request.knowledgeIds()
                : (request.sourceQuestionId() != null ? knowledgeIdsOf(request.sourceQuestionId()) : List.of());
        validateKnowledgeIds(knowledgeIds);
        String knowledgeName = knowledgeIds.isEmpty() ? "" : knowledgeName(knowledgeIds.get(0));

        return new AiGenerateSource(subject, questionType, stem, optionsJson, answer,
                fallbackDifficulty, knowledgeName);
    }

    /** 真实调用模型生成一道候选题（不落库）：单题失败抛出异常，由调用方决定如何记录 */
    public AiDraftOutcome generateOneDraft(AiGenerateSource source, Long modelId,
                                           Integer rangeMin, Integer rangeMax, List<String> warnings) {
        LlmResult result = aiGateway.generateVariant(source.stem(), source.optionsJson(), source.answer(),
                source.knowledgeName(), modelId);
        boolean demo = result.content() != null && result.content().startsWith(AiOutputFilter.DEMO_TAG);
        Map<String, Object> parsed = parseAiJson(result.content());
        AiQuestionDraft draft = new AiQuestionDraft(source.subject(), source.questionType(),
                String.valueOf(parsed.getOrDefault("stem", source.stem())),
                convertOptions(parsed.get("options")),
                String.valueOf(parsed.getOrDefault("answer", source.answer())),
                resolveDifficulty(parsed.get("difficulty"), rangeMin, rangeMax,
                        source.fallbackDifficulty(), warnings));
        if (demo) {
            // 演示模式输出只用于本地预览，不冒充真实模型结果；结构校验从简但明确标注
            AiSecurityTrace.record("OUTPUT", "出题结果校验", AiSecurityTrace.Status.MASKED,
                    "AI_DEMO_OUTPUT", "演示模式输出，仅用于预览，未作为真实结果使用", null);
        } else {
            // 模型安全：先通过题量/题型/答案结构校验，再交给教师预览
            validateDraftStructure(draft);
            AiSecurityTrace.pass("OUTPUT", "出题结果校验", "题型、选项与答案结构符合要求");
        }
        return new AiDraftOutcome(draft, demo);
    }

    /**
     * 出题结果业务校验：题干非空；选择题选项键唯一且答案能在选项中定位；
     * 判断题答案可归一；填空题/简答题答案非空。
     */
    private void validateDraftStructure(AiQuestionDraft draft) {
        if (draft.stem() == null || draft.stem().isBlank() || "null".equals(draft.stem())) {
            throw invalidOutput("AI 返回的题干为空，结果未采用");
        }
        String type = draft.questionType();
        String answer = draft.answer() == null ? "" : draft.answer().trim();
        if ("SINGLE_CHOICE".equals(type) || "MULTIPLE_CHOICE".equals(type)) {
            List<OptionDto> options = draft.options();
            if (options == null || options.size() < 2) {
                throw invalidOutput("AI 返回的选择题选项不足，结果未采用");
            }
            List<String> keys = new ArrayList<>();
            for (OptionDto option : options) {
                if (option == null || option.key() == null || option.key().isBlank()
                        || option.content() == null || option.content().isBlank()) {
                    throw invalidOutput("AI 返回的选项缺少标识或内容，结果未采用");
                }
                String key = option.key().trim().toUpperCase();
                if (keys.contains(key)) {
                    throw invalidOutput("AI 返回的选项标识重复，结果未采用");
                }
                keys.add(key);
            }
            List<String> answerKeys = new ArrayList<>();
            for (char c : answer.toUpperCase().toCharArray()) {
                if (c >= 'A' && c <= 'H') {
                    answerKeys.add(String.valueOf(c));
                }
            }
            if (answerKeys.isEmpty() || !keys.containsAll(answerKeys)) {
                throw invalidOutput("AI 返回的答案无法在选项中定位，结果未采用");
            }
            if ("SINGLE_CHOICE".equals(type) && answerKeys.size() != 1) {
                throw invalidOutput("单选题答案必须且只能包含一个选项，结果未采用");
            }
        } else if ("TRUE_FALSE".equals(type)) {
            String normalized = answer.replaceAll("\\s+", "").toUpperCase();
            boolean valid = java.util.Set.of("对", "正确", "TRUE", "T", "1", "√", "是",
                            "错", "错误", "FALSE", "F", "0", "×", "否")
                    .contains(normalized);
            if (!valid) {
                throw invalidOutput("AI 返回的判断题答案无法识别，结果未采用");
            }
        } else if (answer.isBlank() || "null".equals(answer)) {
            throw invalidOutput("AI 返回的答案为空，结果未采用");
        }
    }

    /** 记录真实输出校验失败事件，并携带事件编号供页面弹窗与任务项去重 */
    private BusinessException invalidOutput(String message) {
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                "AI_OUTPUT_INVALID", "AI_OUTPUT_STRUCTURE_INVALID", "MEDIUM", "MANUAL", "REVIEW",
                null, null, message);
        AiSecurityTrace.review("OUTPUT", "出题结果校验", "AI_OUTPUT_STRUCTURE_INVALID", message);
        return new BusinessException(ErrorCode.AI_OUTPUT_INVALID, message).withEventId(eventId);
    }

    /**
     * 保存勾选的 AI 生成题（V2.11 M4）：教师已预览确认，直接以 APPROVED 入库，
     * sourceType=VARIANT 保留溯源（sourceQuestionId 可空表示手动输入母题）。
     */
    @Transactional
    public List<Long> saveGenerated(AiGenerateSaveRequest request) {
        if (request.sourceQuestionId() != null) {
            requireVisibleQuestion(request.sourceQuestionId());
        }
        List<Long> ids = new ArrayList<>();
        for (AiGenerateSaveRequest.DraftItem item : request.items()) {
            validateKnowledgeIds(item.knowledgeIds());
            // 保存前再次校验结构：防止绕过预览直接提交不合法题目
            validateDraftStructure(new AiQuestionDraft(item.subject(), item.questionType(),
                    item.stem(), item.options(), item.answer(), item.difficulty()));
            Question variant = new Question();
            variant.setSubject(item.subject().trim());
            variant.setQuestionType(item.questionType());
            variant.setStem(item.stem());
            variant.setOptionsJson(toOptionsJson(item.options()));
            variant.setAnswer(item.answer());
            variant.setDifficulty(item.difficulty());
            variant.setSourceType("VARIANT");
            variant.setSourceQuestionId(request.sourceQuestionId());
            variant.setReviewStatus("APPROVED");
            variant.setStatus(1);
            variant.setCreatedBy(SecurityUtils.currentUserId());
            variant.setVisibility("PRIVATE");
            questionMapper.insert(variant);
            bindKnowledge(variant.getId(), item.knowledgeIds());
            ids.add(variant.getId());
        }
        return ids;
    }

    public List<QuestionDetailResponse> listVariants(Long sourceId) {
        requireVisibleQuestion(sourceId);
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<Question>()
                .eq(Question::getSourceQuestionId, sourceId)
                .eq(Question::getStatus, 1);
        if (!isAdmin()) {
            Long userId = SecurityUtils.currentUserId();
            wrapper.and(w -> w.eq(Question::getCreatedBy, userId)
                    .or().eq(Question::getVisibility, "PUBLIC"));
        }
        return questionMapper.selectList(wrapper.orderByDesc(Question::getId))
                .stream()
                .map(this::toDetail)
                .toList();
    }

    @Transactional
    public void review(Long variantId, QuestionReviewRequest request) {
        Question question = requireEditableQuestion(requireQuestion(variantId));
        if (!"VARIANT".equals(question.getSourceType())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "仅变式题需要审核");
        }
        if (!"PENDING_REVIEW".equals(question.getReviewStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该题已审核，请勿重复操作");
        }
        Question update = new Question();
        update.setId(variantId);
        update.setReviewStatus("APPROVE".equals(request.decision()) ? "APPROVED" : "REJECTED");
        questionMapper.updateById(update);
    }

    // ---------- 内部 ----------

    private Question requireQuestion(Long id) {
        Question question = questionMapper.selectById(id);
        if (question == null || question.getStatus() == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "试题不存在");
        }
        return question;
    }

    private boolean isAdmin() {
        return "ADMIN".equals(SecurityUtils.currentRole());
    }

    /** 可见：管理员、创建者本人、PUBLIC 题；其余 40301 */
    private Question requireVisibleQuestion(Long id) {
        Question question = requireQuestion(id);
        if (isAdmin()) {
            return question;
        }
        if (Objects.equals(question.getCreatedBy(), SecurityUtils.currentUserId())) {
            return question;
        }
        if ("PUBLIC".equals(question.getVisibility())) {
            return question;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该试题");
    }

    /** 可编辑：管理员或创建教师本人；其余 40301 */
    private Question requireEditableQuestion(Question question) {
        if (isAdmin()) {
            return question;
        }
        if (!Objects.equals(question.getCreatedBy(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅创建教师或管理员可编辑该试题");
        }
        return question;
    }

    private QuestionDetailResponse toDetail(Question question) {
        return new QuestionDetailResponse(question.getId(), question.getSubject(), question.getQuestionType(),
                question.getStem(), parseOptions(question.getOptionsJson()), question.getAnswer(),
                question.getDifficulty(), question.getSourceType(), question.getSourceQuestionId(),
                question.getReviewStatus(), question.getStatus(), question.getAiWarningsJson(),
                knowledgeIdsOf(question.getId()), question.getVisibility());
    }

    private boolean isReferenced(Long questionId) {
        long inPapers = paperQuestionMapper.selectCount(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getQuestionId, questionId));
        if (inPapers > 0) {
            return true;
        }
        long inAssignments = assignmentQuestionMapper.selectCount(new LambdaQueryWrapper<AssignmentQuestion>()
                .eq(AssignmentQuestion::getQuestionId, questionId));
        if (inAssignments > 0) {
            return true;
        }
        return answerRecordMapper.selectCount(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getQuestionId, questionId)) > 0;
    }

    private void validateKnowledgeIds(List<Long> knowledgeIds) {
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            return;
        }
        List<Long> distinct = knowledgeIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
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
        for (Long knowledgeId : knowledgeIds.stream().filter(java.util.Objects::nonNull).distinct().toList()) {
            QuestionKnowledge relation = new QuestionKnowledge();
            relation.setQuestionId(questionId);
            relation.setKnowledgeId(knowledgeId);
            relation.setIsPrimary(index == 0 ? 1 : 0);
            questionKnowledgeMapper.insert(relation);
            index++;
        }
    }

    private List<Long> knowledgeIdsOf(Long questionId) {
        return questionKnowledgeMapper
                .selectList(new LambdaQueryWrapper<QuestionKnowledge>()
                        .eq(QuestionKnowledge::getQuestionId, questionId))
                .stream()
                .map(QuestionKnowledge::getKnowledgeId)
                .toList();
    }

    private String knowledgeName(Long knowledgeId) {
        Knowledge knowledge = knowledgeMapper.selectById(knowledgeId);
        return knowledge == null ? "" : knowledge.getName();
    }

    private Integer resolveDifficulty(Object aiValue, Integer rangeMin, Integer rangeMax,
                                      Integer fallback, List<String> warnings) {
        Integer difficulty = null;
        if (aiValue instanceof Number number) {
            difficulty = number.intValue();
        } else if (aiValue != null) {
            try {
                difficulty = Integer.valueOf(String.valueOf(aiValue).trim());
            } catch (NumberFormatException ignored) {
                difficulty = null;
            }
        }
        if (difficulty == null || difficulty < 1 || difficulty > 5) {
            warnings.add("AI 返回难度缺失或越界，已回退为原题难度");
            return fallback;
        }
        if (rangeMin != null && rangeMax != null
                && (difficulty < rangeMin || difficulty > rangeMax)) {
            warnings.add("AI 返回难度 " + difficulty + " 超出要求区间，保留原值待教师审核");
        }
        return difficulty;
    }

    private String toOptionsJson(List<OptionDto> options) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        return writeJson(options);
    }

    private List<OptionDto> convertOptions(Object aiOptions) {
        if (aiOptions == null) {
            return List.of();
        }
        try {
            return objectMapper.convertValue(aiOptions, new TypeReference<List<OptionDto>>() {
            });
        } catch (IllegalArgumentException e) {
            log.warn("AI 返回选项无法解析，返回空列表");
            return List.of();
        }
    }

    private List<OptionDto> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<OptionDto>>() {
            });
        } catch (Exception e) {
            log.warn("选项 JSON 解析失败，返回空列表");
            return List.of();
        }
    }

    private Map<String, Object> parseAiJson(String content) {
        String json = content == null ? "" : content;
        if (json.startsWith(AiOutputFilter.DEMO_TAG)) {
            json = json.substring(AiOutputFilter.DEMO_TAG.length());
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE, "AI 返回内容无法解析");
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "数据序列化失败");
        }
    }
}
