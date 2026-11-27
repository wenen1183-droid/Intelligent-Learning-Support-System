package com.zhuxue.smartstudy.module.assignment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.assignment.dto.AdjustScoreRequest;
import com.zhuxue.smartstudy.module.assignment.dto.RegradeRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionAnswerSaveRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionCreateRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionCreateResponse;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionDetailResponse;
import com.zhuxue.smartstudy.module.assignment.entity.Assignment;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.assignment.dto.ErrorTagView;
import com.zhuxue.smartstudy.module.grading.entity.AnswerErrorTag;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.entity.ErrorTag;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerErrorTagMapper;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.grading.mapper.ErrorTagMapper;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学生作答与提交（接口清单 2.6 /submissions）。
 * 学生侧响应不含答案/置信度/复核字段（VO 3.2）。
 */
@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    private final SubmissionMapper submissionMapper;
    private final AssignmentMapper assignmentMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final AnswerErrorTagMapper answerErrorTagMapper;
    private final ErrorTagMapper errorTagMapper;
    private final QuestionMapper questionMapper;
    private final ClassScopeGuard classScopeGuard;
    private final GradingService gradingService;
    private final ObjectMapper objectMapper;

    public SubmissionService(SubmissionMapper submissionMapper,
                             AssignmentMapper assignmentMapper,
                             AssignmentQuestionMapper assignmentQuestionMapper,
                             AnswerRecordMapper answerRecordMapper,
                             AnswerErrorTagMapper answerErrorTagMapper,
                             ErrorTagMapper errorTagMapper,
                             QuestionMapper questionMapper,
                             ClassScopeGuard classScopeGuard,
                             GradingService gradingService,
                             ObjectMapper objectMapper) {
        this.submissionMapper = submissionMapper;
        this.assignmentMapper = assignmentMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.answerErrorTagMapper = answerErrorTagMapper;
        this.errorTagMapper = errorTagMapper;
        this.questionMapper = questionMapper;
        this.classScopeGuard = classScopeGuard;
        this.gradingService = gradingService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public SubmissionCreateResponse create(Long assignmentId, SubmissionCreateRequest request) {
        Assignment assignment = requireAssignment(assignmentId);
        if (!"PUBLISHED".equals(assignment.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业尚未发布，无法作答");
        }
        classScopeGuard.requireStudentInClass(assignment.getClassId());
        if (assignment.getDueAt() != null && LocalDateTime.now().isAfter(assignment.getDueAt())
                && assignment.getAllowLate() != null && assignment.getAllowLate() == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "已超过截止时间且该作业不允许逾期提交");
        }

        Integer next = nextAttemptNo(assignmentId, SecurityUtils.currentUserId());
        if (request != null && request.attemptNo() != null && !request.attemptNo().equals(next)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "作答序号必须为 " + next);
        }

        Submission submission = new Submission();
        submission.setAssignmentId(assignmentId);
        submission.setStudentId(SecurityUtils.currentUserId());
        submission.setAttemptNo(next);
        submission.setStatus("DRAFT");
        submissionMapper.insert(submission);
        return new SubmissionCreateResponse(submission.getId(), submission.getAttemptNo(), "DRAFT");
    }

    @Transactional
    public void saveAnswers(Long submissionId, SubmissionAnswerSaveRequest request) {
        Submission submission = requireOwnedSubmission(submissionId);
        if (!"DRAFT".equals(submission.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅草稿状态可修改作答");
        }
        upsertAnswers(submission, request.answers());
    }

    /**
     * 提交：保存作答 → 状态置 GRADING → 异步批改（接口清单 2.6 Q23）。
     */
    @Transactional
    public void submit(Long submissionId, SubmissionAnswerSaveRequest request) {
        Submission submission = requireOwnedSubmission(submissionId);
        if (!"DRAFT".equals(submission.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该提交已提交，请勿重复提交");
        }
        if (request != null && !request.answers().isEmpty()) {
            upsertAnswers(submission, request.answers());
        }
        long answered = answerRecordMapper.selectCount(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getSubmissionId, submissionId));
        if (answered == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "尚未作答任何题目，无法提交");
        }

        Submission update = new Submission();
        update.setId(submissionId);
        update.setStatus("GRADING");
        update.setSubmittedAt(LocalDateTime.now());
        submissionMapper.updateById(update);
        gradeAfterCommit(submissionId);
    }

    public SubmissionDetailResponse detail(Long submissionId) {
        Submission submission = requireSubmission(submissionId);
        Assignment assignment = requireAssignment(submission.getAssignmentId());
        boolean student = "STUDENT".equals(SecurityUtils.currentRole());
        if (student) {
            if (!Objects.equals(submission.getStudentId(), SecurityUtils.currentUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅可查看本人的提交");
            }
        } else {
            classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        }

        List<AssignmentQuestion> snapshot = assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, assignment.getId())
                        .orderByAsc(AssignmentQuestion::getSeq));
        Map<Long, Question> questions = snapshot.isEmpty() ? Map.of()
                : questionMapper.selectBatchIds(snapshot.stream().map(AssignmentQuestion::getQuestionId).toList())
                        .stream().collect(Collectors.toMap(Question::getId, Function.identity()));
        Map<Long, AnswerRecord> records = answerRecordsOf(submissionId).stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, Function.identity(), (a, b) -> a));
        Map<Long, List<ErrorTagView>> errorTags = errorTagsOf(records.values().stream()
                .map(AnswerRecord::getId).filter(Objects::nonNull).toList());

        BigDecimal maxScore = snapshot.stream()
                .map(AssignmentQuestion::getScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<SubmissionDetailResponse.AnswerView> items = snapshot.stream()
                .map(item -> {
                    Question question = questions.get(item.getQuestionId());
                    AnswerRecord record = records.get(item.getQuestionId());
                    return new SubmissionDetailResponse.AnswerView(
                            record == null ? null : record.getId(),
                            item.getQuestionId(),
                            item.getSeq(),
                            question == null ? null : question.getQuestionType(),
                            question == null ? null : question.getStem(),
                            parseOptions(question == null ? null : question.getOptionsJson()),
                            student || question == null ? null : question.getAnswer(),
                            record == null ? null : record.getStudentAnswer(),
                            record == null ? null : record.getScore(),
                            item.getScore(),
                            record == null ? "PENDING" : record.getGradeStatus(),
                            record == null ? null : record.getAiAnalysis(),
                            student || record == null ? null : record.getConfidence(),
                            student || record == null ? null : record.getReviewedScore(),
                            student || record == null ? null : record.getReviewedComment(),
                            record == null ? List.of() : errorTags.getOrDefault(record.getId(), List.of()));
                })
                .toList();

        return new SubmissionDetailResponse(submission.getId(), submission.getAssignmentId(),
                assignment.getTitle(), submission.getStudentId(), submission.getAttemptNo(),
                submission.getStatus(), submission.getTotalScore(), maxScore,
                submission.getSubmittedAt(), submission.getGradedAt(), items);
    }

    /**
     * 重新批改（教师）：重置指定题目的批改状态并异步重跑 AI 批改。
     * 返回 taskId 复用 submissionId（V0 无独立批改任务表）。
     */
    @Transactional
    public Long regrade(Long submissionId, RegradeRequest request) {
        Submission submission = requireSubmission(submissionId);
        Assignment assignment = requireAssignment(submission.getAssignmentId());
        classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        if (!"GRADED".equals(submission.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已批改的提交可重新批改");
        }

        Set<Long> questionIds = request == null || request.questionIds() == null
                ? Set.of()
                : new LinkedHashSet<>(request.questionIds());
        for (AnswerRecord record : answerRecordsOf(submissionId)) {
            if (!questionIds.isEmpty() && !questionIds.contains(record.getQuestionId())) {
                continue;
            }
            // 重置批改状态并清除人工调整分（重新批改以 AI 结果为准，V2.11 M4）
            answerRecordMapper.update(null, new LambdaUpdateWrapper<AnswerRecord>()
                    .eq(AnswerRecord::getId, record.getId())
                    .set(AnswerRecord::getGradeStatus, "PENDING")
                    .set(AnswerRecord::getReviewedScore, null)
                    .set(AnswerRecord::getReviewedComment, null)
                    .set(AnswerRecord::getReviewedBy, null)
                    .set(AnswerRecord::getReviewedAt, null));
        }

        Submission update = new Submission();
        update.setId(submissionId);
        update.setStatus("GRADING");
        submissionMapper.updateById(update);
        gradeAfterCommit(submissionId);
        return submissionId;
    }

    /**
     * 教师人工调整单题得分（V2.11 M4）：调整分写入 reviewed_score 覆盖 AI 分，
     * 调整后重算提交总分。仅本班教师且提交已批改（GRADED）时允许。
     */
    @Transactional
    public void adjustAnswerScore(Long submissionId, Long answerId, AdjustScoreRequest request) {
        Submission submission = requireSubmission(submissionId);
        Assignment assignment = requireAssignment(submission.getAssignmentId());
        classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        if (!"GRADED".equals(submission.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已批改的提交可调整得分");
        }
        AnswerRecord record = answerRecordMapper.selectById(answerId);
        if (record == null || !record.getSubmissionId().equals(submissionId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "作答记录不存在");
        }
        AssignmentQuestion relation = assignmentQuestionMapper.selectOne(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, submission.getAssignmentId())
                        .eq(AssignmentQuestion::getQuestionId, record.getQuestionId()));
        if (relation != null && relation.getScore() != null
                && request.score().compareTo(relation.getScore()) > 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "调整得分不得超过该题满分 " + relation.getScore());
        }

        AnswerRecord update = new AnswerRecord();
        update.setId(answerId);
        update.setReviewedScore(request.score());
        update.setReviewedComment(request.comment());
        update.setReviewedBy(SecurityUtils.currentUserId());
        update.setReviewedAt(LocalDateTime.now());
        answerRecordMapper.updateById(update);

        gradingService.recalcTotal(submissionId);
    }

    // ---------- 内部 ----------

    /**
     * 事务提交后再触发异步批改，避免异步线程读到尚未提交的 answer_record（FIX-04）。
     * V2.11：按作业「主观题批改方式」决定自动批改范围——
     * AUTO 全量自动；ON_DEMAND/MANUAL 仅客观题规则判分（不消耗大模型），主观题留 PENDING 等教师。
     */
    private void gradeAfterCommit(Long submissionId) {
        boolean objectiveOnly = isOnDemandOrManual(submissionId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    gradingService.gradeAsync(submissionId, objectiveOnly);
                }
            });
        } else {
            gradingService.gradeAsync(submissionId, objectiveOnly);
        }
    }

    /** V2.11：查询提交所属作业的主观题批改方式是否为 ON_DEMAND/MANUAL */
    private boolean isOnDemandOrManual(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            return false;
        }
        Assignment assignment = assignmentMapper.selectById(submission.getAssignmentId());
        String mode = assignment == null ? null : assignment.getSubjectiveGradeMode();
        return "ON_DEMAND".equals(mode) || "MANUAL".equals(mode);
    }

    private void upsertAnswers(Submission submission, List<SubmissionAnswerSaveRequest.Answer> answers) {
        Set<Long> allowed = assignmentQuestionMapper.selectList(
                        new LambdaQueryWrapper<AssignmentQuestion>()
                                .eq(AssignmentQuestion::getAssignmentId, submission.getAssignmentId()))
                .stream()
                .map(AssignmentQuestion::getQuestionId)
                .collect(Collectors.toSet());

        Map<Long, AnswerRecord> existing = answerRecordsOf(submission.getId()).stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, Function.identity(), (a, b) -> a));

        // 同一请求重复 questionId 时只保留最后一条，避免撞唯一键
        Map<Long, SubmissionAnswerSaveRequest.Answer> deduped = new LinkedHashMap<>();
        for (SubmissionAnswerSaveRequest.Answer answer : answers) {
            deduped.put(answer.questionId(), answer);
        }

        for (SubmissionAnswerSaveRequest.Answer answer : deduped.values()) {
            if (!allowed.contains(answer.questionId())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE,
                        "试题 " + answer.questionId() + " 不属于本次作业");
            }
            AnswerRecord record = existing.get(answer.questionId());
            if (record == null) {
                AnswerRecord created = new AnswerRecord();
                created.setSubmissionId(submission.getId());
                created.setStudentId(submission.getStudentId());
                created.setQuestionId(answer.questionId());
                created.setAnswerType(answer.answerType() == null ? "TEXT" : answer.answerType());
                created.setStudentAnswer(answer.studentAnswer());
                created.setGradeStatus("PENDING");
                created.setReviewStatus("NONE");
                answerRecordMapper.insert(created);
                existing.put(answer.questionId(), created);
            } else {
                AnswerRecord update = new AnswerRecord();
                update.setId(record.getId());
                update.setAnswerType(answer.answerType() == null ? "TEXT" : answer.answerType());
                update.setStudentAnswer(answer.studentAnswer());
                answerRecordMapper.updateById(update);
            }
        }
    }

    private Integer nextAttemptNo(Long assignmentId, Long studentId) {
        Submission latest = submissionMapper.selectOne(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getAssignmentId, assignmentId)
                .eq(Submission::getStudentId, studentId)
                .orderByDesc(Submission::getAttemptNo)
                .last("LIMIT 1"));
        return latest == null ? 1 : latest.getAttemptNo() + 1;
    }

    private List<AnswerRecord> answerRecordsOf(Long submissionId) {
        return answerRecordMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getSubmissionId, submissionId));
    }

    /**
     * 批量加载答题记录的错因标签，避免逐条查询。
     */
    private Map<Long, List<ErrorTagView>> errorTagsOf(List<Long> answerIds) {
        if (answerIds.isEmpty()) {
            return Map.of();
        }
        List<AnswerErrorTag> relations = answerErrorTagMapper.selectList(
                new LambdaQueryWrapper<AnswerErrorTag>().in(AnswerErrorTag::getAnswerId, answerIds));
        if (relations.isEmpty()) {
            return Map.of();
        }
        Map<Long, ErrorTag> tags = errorTagMapper
                .selectBatchIds(relations.stream().map(AnswerErrorTag::getErrorTagId).distinct().toList())
                .stream().collect(Collectors.toMap(ErrorTag::getId, Function.identity()));
        Map<Long, List<ErrorTagView>> result = new HashMap<>();
        for (AnswerErrorTag relation : relations) {
            ErrorTag tag = tags.get(relation.getErrorTagId());
            if (tag == null) {
                continue;
            }
            result.computeIfAbsent(relation.getAnswerId(), key -> new java.util.ArrayList<>())
                    .add(new ErrorTagView(tag.getId(), tag.getCode(), tag.getName()));
        }
        return result;
    }

    private Submission requireSubmission(Long id) {
        Submission submission = submissionMapper.selectById(id);
        if (submission == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "提交记录不存在");
        }
        return submission;
    }

    private Submission requireOwnedSubmission(Long id) {
        Submission submission = requireSubmission(id);
        if (!Objects.equals(submission.getStudentId(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅可操作本人的提交");
        }
        return submission;
    }

    private Assignment requireAssignment(Long id) {
        Assignment assignment = assignmentMapper.selectById(id);
        if (assignment == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "作业不存在");
        }
        return assignment;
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
}
