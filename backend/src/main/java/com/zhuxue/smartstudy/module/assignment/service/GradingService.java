package com.zhuxue.smartstudy.module.assignment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.gateway.AiGateway;
import com.zhuxue.smartstudy.ai.gateway.LlmResult;
import com.zhuxue.smartstudy.ai.guard.AiDataGuard;
import com.zhuxue.smartstudy.ai.guard.AiOutputFilter;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.grading.dto.ParsedGrade;
import com.zhuxue.smartstudy.module.grading.entity.AnswerErrorTag;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.entity.ErrorTag;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerErrorTagMapper;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.grading.mapper.ErrorTagMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI 批改（接口清单 2.6 / Q23）：submit 与 regrade 均返回 202，由本服务异步逐题批改。
 * 客观题（单选/多选/判断）本地比对答案，不调用模型；主观题走 AI。
 * V2.11 M3：教师人工复核流程已删除，低置信度不再置 PENDING，批改完成即 GRADED。
 */
@Service
public class GradingService {

    private static final Logger log = LoggerFactory.getLogger(GradingService.class);

    /** 本地判分题型（FIX-05）；客观题规则判分不消耗大模型调用 */
    public static final Set<String> OBJECTIVE_TYPES =
            Set.of("SINGLE_CHOICE", "MULTIPLE_CHOICE", "TRUE_FALSE");

    /** 规格 4.9 / 6.6：主观题置信度低于 0.7 时转人工复核，不自动采用 */
    private static final BigDecimal LOW_CONFIDENCE_THRESHOLD = new BigDecimal("0.7");

    private static final Set<String> TRUE_VALUES = Set.of("对", "正确", "TRUE", "T", "1", "√", "是");
    private static final Set<String> FALSE_VALUES = Set.of("错", "错误", "FALSE", "F", "0", "×", "否");

    private final AiGateway aiGateway;
    private final SubmissionMapper submissionMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final QuestionMapper questionMapper;
    private final ErrorTagMapper errorTagMapper;
    private final AnswerErrorTagMapper answerErrorTagMapper;
    private final ObjectMapper objectMapper;
    private final AiDataGuard dataGuard;
    private final SecurityEventService securityEventService;

    public GradingService(AiGateway aiGateway,
                          SubmissionMapper submissionMapper,
                          AssignmentQuestionMapper assignmentQuestionMapper,
                          AnswerRecordMapper answerRecordMapper,
                          QuestionMapper questionMapper,
                          ErrorTagMapper errorTagMapper,
                          AnswerErrorTagMapper answerErrorTagMapper,
                          ObjectMapper objectMapper,
                          AiDataGuard dataGuard,
                          SecurityEventService securityEventService) {
        this.aiGateway = aiGateway;
        this.submissionMapper = submissionMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.questionMapper = questionMapper;
        this.errorTagMapper = errorTagMapper;
        this.answerErrorTagMapper = answerErrorTagMapper;
        this.objectMapper = objectMapper;
        this.dataGuard = dataGuard;
        this.securityEventService = securityEventService;
    }

    /**
     * 异步批改入口（提交后自动 / 教师重新批改）：同一事务内完成该提交下全部题目批改与总分回写。
     */
    @Async("gradingExecutor")
    @Transactional
    public void gradeAsync(Long submissionId) {
        gradeAsync(submissionId, false);
    }

    /**
     * V2.11：objectiveOnly=true 时仅对客观题做本地规则判分，主观题保持 PENDING 等待教师处理
     * （作业主观题批改方式为 ON_DEMAND/MANUAL 时，学生提交后不自动消耗大模型调用）。
     * 开始处理前先把待批记录置 GRADING，保证批改期间提交状态正确显示"批改中"。
     */
    public void gradeAsync(Long submissionId, boolean objectiveOnly) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            return;
        }
        List<AssignmentQuestion> snapshot = assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, submission.getAssignmentId())
                        .orderByAsc(AssignmentQuestion::getSeq));
        if (snapshot.isEmpty()) {
            return;
        }
        Map<Long, Question> questions = questionMapper
                .selectBatchIds(snapshot.stream().map(AssignmentQuestion::getQuestionId).toList())
                .stream().collect(Collectors.toMap(Question::getId, Function.identity()));
        Map<Long, AnswerRecord> answers = answersOf(submissionId).stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, Function.identity(), (a, b) -> a));

        // 将本次要处理的记录置 GRADING（PENDING 语义改为"等待教师触发"，见 recalcTotal）
        List<AnswerRecord> toProcess = snapshot.stream()
                .map(item -> answers.get(item.getQuestionId()))
                .filter(Objects::nonNull)
                .filter(record -> {
                    if (!objectiveOnly) {
                        return true;
                    }
                    Question q = questions.get(record.getQuestionId());
                    return q != null && OBJECTIVE_TYPES.contains(q.getQuestionType());
                })
                .toList();
        for (AnswerRecord record : toProcess) {
            if ("PENDING".equals(record.getGradeStatus())) {
                answerRecordMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AnswerRecord>()
                        .eq(AnswerRecord::getId, record.getId())
                        .set(AnswerRecord::getGradeStatus, "GRADING"));
                record.setGradeStatus("GRADING");
            }
        }

        for (AssignmentQuestion item : snapshot) {
            AnswerRecord record = answers.get(item.getQuestionId());
            if (record == null) {
                continue;
            }
            Question question = questions.get(item.getQuestionId());
            if (question == null) {
                markFailed(record.getId());
                continue;
            }
            if (objectiveOnly && !OBJECTIVE_TYPES.contains(question.getQuestionType())) {
                continue; // 主观题留 PENDING，等待教师触发
            }
            gradeOne(record, question, item.getScore());
        }
        recalcTotal(submissionId);
    }

    /**
     * 依据 answer_record 重算提交总分与状态。
     * V2.11：仅 GRADING（AI 执行中）使提交保持"批改中"；PENDING 表示主观题等待教师处理
     * （ON_DEMAND/MANUAL 模式下提交即视为完成处理，客观题已自动判分，总分按已批题合计显示"暂计"）。
     * 单题有效得分：教师人工调整分（reviewed_score）优先，否则 AI 批改分（V2.11 M4）。
     */
    @Transactional
    public void recalcTotal(Long submissionId) {
        List<AnswerRecord> answers = answersOf(submissionId);
        BigDecimal total = answers.stream()
                .map(this::effectiveScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean grading = answers.stream()
                .anyMatch(a -> "GRADING".equals(a.getGradeStatus()));

        Submission update = new Submission();
        update.setId(submissionId);
        update.setTotalScore(total);
        update.setStatus(grading ? "GRADING" : "GRADED");
        if (!grading) {
            update.setGradedAt(LocalDateTime.now());
        }
        submissionMapper.updateById(update);
    }

    // ---------- 内部 ----------

    private void gradeOne(AnswerRecord record, Question question, BigDecimal maxScore) {
        if (OBJECTIVE_TYPES.contains(question.getQuestionType())) {
            gradeObjective(record, question, maxScore);
            return;
        }
        try {
            ParsedGrade parsed = gradeSubjective(question, record.getStudentAnswer(), maxScore, null);
            AnswerRecord update = new AnswerRecord();
            update.setId(record.getId());
            update.setScore(parsed.score());
            update.setConfidence(parsed.confidence());
            update.setAiAnalysis(parsed.analysis());
            update.setGradeStatus("GRADED");
            update.setReviewStatus("NONE");
            answerRecordMapper.updateById(update);
            record.setScore(parsed.score());
            record.setReviewStatus("NONE");
            saveErrorTags(record.getId(), parsed.errorTags());
        } catch (BusinessException e) {
            log.warn("批改被拦截或失败 answerId={} code={}", record.getId(), e.getErrorCode().getCode());
            if (isSecurityReason(e.getErrorCode())) {
                // 安全拦截/结果不合法：不改动已有成绩，标记待人工复核
                markReview(record.getId());
            } else {
                markFailed(record.getId());
            }
        } catch (Exception e) {
            log.warn("批改异常 answerId={} err={}", record.getId(), e.getMessage());
            markFailed(record.getId());
        }
    }

    /**
     * 主观题 AI 批改（V2.11 抽取复用）：调用统一模型网关并解析结果，分数/置信度范围校验。
     * modelId 为空走 GRADE 场景默认模型。供自动批改与教师触发的批改任务共用。
     * <p>
     * 数据安全：先检查作答正文中的身份信息，能脱敏且保留评分语义则用脱敏文本外发，
     * 否则不发送模型并抛出 DATA_EXPORT_BLOCKED（由页面提供转人工批改）。
     * 模型安全：输出必须包含可解析的 score 且位于 0～该题满分，confidence 位于 0～1，
     * 不合法抛 AI_OUTPUT_INVALID，由调用方标记待人工复核，绝不按零分或满分截断。
     */
    public ParsedGrade gradeSubjective(Question question, String studentAnswer, BigDecimal maxScore, Long modelId) {
        AiDataGuard.DataCheck dataCheck = dataGuard.inspectStudentAnswer(studentAnswer);
        if (dataCheck.masked() && dataCheck.needsManual()) {
            Long eventId = securityEventService.record(SecurityEventService.MODULE_DATA,
                    "DATA_EXPORT_BLOCKED", "DATA_PII_ESSENTIAL", "HIGH", "MANUAL", "BLOCKED",
                    "ANSWER_RECORD", null,
                    "作答正文以身份信息为主，脱敏后无法保留评分语义，未发送给 AI，转人工复核");
            AiSecurityTrace.review("DATA", "作答数据检查", "DATA_PII_ESSENTIAL",
                    "作答正文以身份信息为主，脱敏后无法保留评分语义，转人工复核");
            AiSecurityTrace.skipped("AI_CALL", "模型调用");
            throw new BusinessException(ErrorCode.DATA_EXPORT_BLOCKED,
                    "这份作答包含需要人工处理的信息，未发送给 AI").withEventId(eventId);
        }
        if (dataCheck.masked()) {
            AiSecurityTrace.masked("DATA", "作答数据检查", String.join(",", dataCheck.rules()),
                    "已在作答正文中脱敏身份信息，仅发送评分必要字段");
        } else {
            AiSecurityTrace.pass("DATA", "作答数据检查",
                    "仅发送题干、参考答案、满分与必要作答，不含姓名/学号等身份字段");
        }

        LlmResult result = aiGateway.gradeQuestion(question.getStem(), question.getQuestionType(), question.getAnswer(),
                dataCheck.text(), maxScore.toPlainString(), modelId);
        Map<String, Object> parsed = parseAiJson(result.content());

        BigDecimal score = requireScore(parsed.get("score"), maxScore);
        BigDecimal confidence = requireConfidence(parsed.get("confidence"));
        if (confidence.compareTo(LOW_CONFIDENCE_THRESHOLD) < 0) {
            // 低置信度不自动采用：保留已有成绩，转人工复核（只影响该题）
            throw lowConfidence(confidence);
        }
        Object analysis = parsed.get("analysis");
        AiSecurityTrace.pass("OUTPUT", "评分结果校验",
                "score=" + score.toPlainString() + " 在 0～" + maxScore.toPlainString() + " 内，confidence=" + confidence.toPlainString());
        return new ParsedGrade(score, confidence,
                analysis == null ? null : String.valueOf(analysis), parsed.get("errorTags"));
    }

    /** score 必须存在、可解析且位于 0～该题满分；缺失或越界一律不采用 */
    private BigDecimal requireScore(Object value, BigDecimal maxScore) {
        if (value == null) {
            throw outputInvalid("AI 评分结果缺少 score 字段，成绩未更新");
        }
        BigDecimal score;
        try {
            score = new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw outputInvalid("AI 评分结果的 score 无法解析，成绩未更新");
        }
        if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(maxScore) > 0) {
            throw outputInvalid("建议分 " + score.toPlainString() + " 超出该题满分 "
                    + maxScore.toPlainString() + "，成绩未更新");
        }
        return score;
    }

    /** confidence 必须存在且位于 0～1（业务约定），否则视为结果不可采用 */
    private BigDecimal requireConfidence(Object value) {
        if (value == null) {
            throw outputInvalid("AI 评分结果缺少 confidence 字段，结果未采用");
        }
        BigDecimal confidence;
        try {
            confidence = new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw outputInvalid("AI 评分结果的 confidence 无法解析，结果未采用");
        }
        if (confidence.compareTo(BigDecimal.ZERO) < 0 || confidence.compareTo(BigDecimal.ONE) > 0) {
            throw outputInvalid("confidence=" + confidence.toPlainString() + " 超出 0～1，结果未采用");
        }
        return confidence;
    }

    /** 置信度低于 0.7：记录真实事件与检查结论，结果不采用 */
    private BusinessException lowConfidence(BigDecimal confidence) {
        String message = "AI 置信度 " + confidence.toPlainString()
                + " 低于 0.7，结果未采用，请人工复核";
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                "AI_OUTPUT_INVALID", "AI_OUTPUT_LOW_CONFIDENCE", "MEDIUM", "MANUAL", "REVIEW",
                null, null, message);
        AiSecurityTrace.review("OUTPUT", "评分结果校验", "AI_OUTPUT_LOW_CONFIDENCE", message);
        return new BusinessException(ErrorCode.AI_OUTPUT_INVALID, message).withEventId(eventId);
    }

    /** 记录真实的输出校验失败事件，并把事件编号带给调用方（任务项弹窗去重） */
    private BusinessException outputInvalid(String message) {
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                "AI_OUTPUT_INVALID", "AI_OUTPUT_SCORE_INVALID", "MEDIUM", "MANUAL", "REVIEW",
                null, null, message);
        AiSecurityTrace.review("OUTPUT", "评分结果校验", "AI_OUTPUT_SCORE_INVALID", message);
        return new BusinessException(ErrorCode.AI_OUTPUT_INVALID, message).withEventId(eventId);
    }

    /**
     * 客观题本地判分：全对给满分，否则 0 分，置信度 1。
     */
    private void gradeObjective(AnswerRecord record, Question question, BigDecimal maxScore) {
        BigDecimal score = objectiveScore(question, record.getStudentAnswer(), maxScore);
        boolean correct = score.compareTo(maxScore) == 0;
        AnswerRecord update = new AnswerRecord();
        update.setId(record.getId());
        update.setScore(score);
        update.setConfidence(BigDecimal.ONE);
        update.setReviewStatus("NONE");
        update.setGradeStatus("GRADED");
        update.setAiAnalysis(correct ? "客观题自动判分：正确" : "客观题自动判分：错误");
        answerRecordMapper.updateById(update);
        record.setScore(score);
        record.setReviewStatus("NONE");
    }

    /**
     * 客观题规则判分（V2.11 抽取复用）：返回得分（满分或 0），不写库，不调用大模型。
     */
    public BigDecimal objectiveScore(Question question, String studentAnswer, BigDecimal maxScore) {
        boolean correct = answersEqual(question.getQuestionType(),
                question.getAnswer(), studentAnswer);
        return correct ? maxScore : BigDecimal.ZERO;
    }

    /**
     * 答案比对：去空白/逗号/分号并转大写；判断题归一为对/错；多选题拆字母排序后比较。
     */
    private boolean answersEqual(String questionType, String answer, String studentAnswer) {
        if (answer == null || studentAnswer == null
                || answer.isBlank() || studentAnswer.isBlank()) {
            return false;
        }
        if ("TRUE_FALSE".equals(questionType)) {
            return normalizeTrueFalse(answer).equals(normalizeTrueFalse(studentAnswer));
        }
        if ("MULTIPLE_CHOICE".equals(questionType)) {
            return lettersOf(answer).equals(lettersOf(studentAnswer));
        }
        return normalizeChoice(answer).equals(normalizeChoice(studentAnswer));
    }

    private String normalizeChoice(String value) {
        return value.replaceAll("[\\s,，;；、]", "").toUpperCase(Locale.ROOT);
    }

    private String normalizeTrueFalse(String value) {
        String normalized = normalizeChoice(value);
        if (TRUE_VALUES.contains(normalized)) {
            return "TRUE";
        }
        if (FALSE_VALUES.contains(normalized)) {
            return "FALSE";
        }
        return normalized;
    }

    private String lettersOf(String value) {
        String normalized = normalizeChoice(value);
        List<String> letters = new ArrayList<>();
        for (char c : normalized.toCharArray()) {
            if (c >= 'A' && c <= 'H') {
                letters.add(String.valueOf(c));
            }
        }
        letters.sort(String::compareTo);
        return String.join("", letters);
    }

    /**
     * 错因标签：LLM 返回 errorTags（code 列表或对象数组），按 code 查 error_tag 并写 answer_error_tag。
     */
    /** V2.11 改为 public：教师触发的批改任务采用结果时复用错因标签落库逻辑 */
    public void saveErrorTags(Long answerId, Object rawTags) {
        answerErrorTagMapper.delete(new LambdaQueryWrapper<AnswerErrorTag>()
                .eq(AnswerErrorTag::getAnswerId, answerId));
        Collection<String> codes = errorTagCodes(rawTags);
        if (codes.isEmpty()) {
            return;
        }
        List<ErrorTag> tags = errorTagMapper.selectList(new LambdaQueryWrapper<ErrorTag>()
                .in(ErrorTag::getCode, codes));
        if (tags.isEmpty()) {
            return;
        }
        Map<String, ErrorTag> byCode = tags.stream()
                .collect(Collectors.toMap(ErrorTag::getCode, Function.identity(), (a, b) -> a));
        int index = 0;
        for (String code : codes) {
            ErrorTag tag = byCode.get(code);
            if (tag == null) {
                continue;
            }
            AnswerErrorTag relation = new AnswerErrorTag();
            relation.setAnswerId(answerId);
            relation.setErrorTagId(tag.getId());
            relation.setIsPrimary(index == 0 ? 1 : 0);
            answerErrorTagMapper.insert(relation);
            index++;
        }
    }

    private Collection<String> errorTagCodes(Object rawTags) {
        Set<String> codes = new LinkedHashSet<>();
        if (rawTags == null) {
            return codes;
        }
        if (rawTags instanceof Collection<?> items) {
            for (Object item : items) {
                if (item == null) {
                    continue;
                }
                if (item instanceof Map<?, ?> map) {
                    Object code = map.get("code");
                    if (code != null && !String.valueOf(code).isBlank()) {
                        codes.add(String.valueOf(code).trim());
                    }
                } else if (!String.valueOf(item).isBlank()) {
                    codes.add(String.valueOf(item).trim());
                }
            }
        }
        return codes;
    }

    private void markFailed(Long answerId) {
        AnswerRecord update = new AnswerRecord();
        update.setId(answerId);
        update.setGradeStatus("FAILED");
        answerRecordMapper.updateById(update);
    }

    /** 待人工复核：只改状态，不清空/不覆盖已有得分与教师调整分 */
    private void markReview(Long answerId) {
        AnswerRecord update = new AnswerRecord();
        update.setId(answerId);
        update.setGradeStatus("REVIEW");
        answerRecordMapper.updateById(update);
    }

    private boolean isSecurityReason(ErrorCode code) {
        return code == ErrorCode.AI_INPUT_BLOCKED
                || code == ErrorCode.AI_OUTPUT_INVALID
                || code == ErrorCode.DATA_EXPORT_BLOCKED;
    }

    private BigDecimal effectiveScore(AnswerRecord record) {
        if (record.getReviewedScore() != null) {
            return record.getReviewedScore();
        }
        return record.getScore() == null ? BigDecimal.ZERO : record.getScore();
    }

    private List<AnswerRecord> answersOf(Long submissionId) {
        return answerRecordMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getSubmissionId, submissionId));
    }

    private BigDecimal decimalOf(Object value, BigDecimal fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private Map<String, Object> parseAiJson(String content) {
        String json = content == null ? "" : content.trim();
        if (json.startsWith(AiOutputFilter.DEMO_TAG)) {
            json = json.substring(AiOutputFilter.DEMO_TAG.length()).trim();
        }
        // 剥离 markdown 代码块围栏（```json ... ```），容忍模型输出格式轻微偏差
        if (json.startsWith("```")) {
            json = json.replaceFirst("^```[a-zA-Z]*[\\r\\n\\s]*", "").replaceFirst("```[\\r\\n\\s]*$", "").trim();
        }
        // 截取首个 { 到最后一个 } 的主体，容忍模型在 JSON 前后附加说明文字
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) {
            json = json.substring(start, end + 1);
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE, "AI 返回内容无法解析");
        }
    }
}
