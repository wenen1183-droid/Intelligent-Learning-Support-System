package com.zhuxue.smartstudy.module.grading.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.module.assignment.entity.Assignment;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.assignment.service.ClassScopeGuard;
import com.zhuxue.smartstudy.module.assignment.service.GradingService;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskApplyRequest;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskCreateRequest;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskView;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.entity.GradeTask;
import com.zhuxue.smartstudy.module.grading.entity.GradeTaskItem;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.grading.mapper.GradeTaskItemMapper;
import com.zhuxue.smartstudy.module.grading.mapper.GradeTaskMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * V2.11 教师触发的 AI 批改任务管理：
 * 创建（绑定具体 submissionId，含作答次数）→ 异步执行（Runner）→ 进度查询（面板刷新恢复）→
 * 失败重试（单题）→ 教师确认采用（写回成绩）。任务结果不直接覆盖成绩，
 * 教师已人工调整（reviewed_score）的题目不会被自动覆盖。
 */
@Service
public class GradeTaskService {

    private final GradeTaskMapper gradeTaskMapper;
    private final GradeTaskItemMapper gradeTaskItemMapper;
    private final SubmissionMapper submissionMapper;
    private final AssignmentMapper assignmentMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final QuestionMapper questionMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final UserMapper userMapper;
    private final LlmModelMapper llmModelMapper;
    private final ClassScopeGuard classScopeGuard;
    private final GradingService gradingService;
    private final GradeTaskRunner gradeTaskRunner;
    private final ObjectMapper objectMapper;
    private final AiSecurityTraceService securityTraceService;

    public GradeTaskService(GradeTaskMapper gradeTaskMapper,
                            GradeTaskItemMapper gradeTaskItemMapper,
                            SubmissionMapper submissionMapper,
                            AssignmentMapper assignmentMapper,
                            AssignmentQuestionMapper assignmentQuestionMapper,
                            QuestionMapper questionMapper,
                            AnswerRecordMapper answerRecordMapper,
                            UserMapper userMapper,
                            LlmModelMapper llmModelMapper,
                            ClassScopeGuard classScopeGuard,
                            GradingService gradingService,
                            GradeTaskRunner gradeTaskRunner,
                            ObjectMapper objectMapper,
                            AiSecurityTraceService securityTraceService) {
        this.gradeTaskMapper = gradeTaskMapper;
        this.gradeTaskItemMapper = gradeTaskItemMapper;
        this.submissionMapper = submissionMapper;
        this.assignmentMapper = assignmentMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.questionMapper = questionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.userMapper = userMapper;
        this.llmModelMapper = llmModelMapper;
        this.classScopeGuard = classScopeGuard;
        this.gradingService = gradingService;
        this.gradeTaskRunner = gradeTaskRunner;
        this.objectMapper = objectMapper;
        this.securityTraceService = securityTraceService;
    }

    /**
     * 创建批改任务（每份提交一个任务）。防重复：同提交存在进行中任务时直接返回该任务。
     * 返回 taskIds 与 skipped（无法批改的提交及原因）。
     */
    @Transactional
    public Map<String, Object> create(GradeTaskCreateRequest request) {
        Long teacherId = SecurityUtils.currentUserId();
        if (request.modelId() != null) {
            validateModel(request.modelId());
        }
        Set<Long> submissionIds = new HashSet<>(request.submissionIds());
        if (submissionIds.size() != request.submissionIds().size()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "提交列表存在重复，请勿混入同一提交的多次记录");
        }

        List<Long> taskIds = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        List<GradeTask> toRun = new ArrayList<>();

        for (Long submissionId : submissionIds) {
            Submission submission = submissionMapper.selectById(submissionId);
            if (submission == null) {
                skipped.add(Map.of("submissionId", submissionId, "reason", "提交不存在"));
                continue;
            }
            Assignment assignment = assignmentMapper.selectById(submission.getAssignmentId());
            if (assignment == null) {
                skipped.add(Map.of("submissionId", submissionId, "reason", "作业不存在"));
                continue;
            }
            // 权限：教师必须任课该班（防止伪造提交 ID）
            try {
                classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
            } catch (BusinessException e) {
                skipped.add(Map.of("submissionId", submissionId, "reason", "无该班级权限"));
                continue;
            }
            if ("DRAFT".equals(submission.getStatus())) {
                skipped.add(Map.of("submissionId", submissionId, "reason", "学生尚未交卷"));
                continue;
            }
            // V2.11 M5 核验补漏：自动批改进行中的提交不可再创建教师任务，避免并发写分
            if ("GRADING".equals(submission.getStatus())) {
                skipped.add(Map.of("submissionId", submissionId, "reason", "自动批改进行中，请稍后再试"));
                continue;
            }
            // 防重复：进行中任务直接返回（重复点击不会创建重复任务）
            GradeTask existing = gradeTaskMapper.selectOne(new LambdaQueryWrapper<GradeTask>()
                    .eq(GradeTask::getSubmissionId, submissionId)
                    .in(GradeTask::getStatus, "PENDING", "RUNNING")
                    .orderByDesc(GradeTask::getId)
                    .last("LIMIT 1"));
            if (existing != null) {
                taskIds.add(existing.getId());
                skipped.add(Map.of("submissionId", submissionId, "reason",
                        "已有进行中的批改任务 taskId=" + existing.getId()));
                continue;
            }

            GradeTask task = new GradeTask();
            task.setSubmissionId(submissionId);
            task.setAssignmentId(assignment.getId());
            task.setTeacherId(teacherId);
            task.setModelId(request.modelId());
            task.setStatus("PENDING");
            task.setTotalItems(0);
            task.setDoneItems(0);
            gradeTaskMapper.insert(task);
            taskIds.add(task.getId());

            int total = insertItems(task, submission, request.questionIds());
            if (total == 0) {
                task.setStatus("COMPLETED");
                gradeTaskMapper.updateById(task);
                skipped.add(Map.of("submissionId", submissionId, "reason", "所选题目在该提交中均无作答记录"));
            } else {
                toRun.add(task);
            }
        }
        // 事务提交后由 Runner 异步执行（事务内触发会因未提交数据读不到任务而静默失败）
        List<Long> runIds = toRun.stream().map(GradeTask::getId).toList();
        triggerAfterCommit(runIds);
        return Map.of("taskIds", taskIds, "skipped", skipped);
    }

    /** 事务提交后再触发异步 Runner，避免异步线程先于事务提交读取任务行 */
    private void triggerAfterCommit(List<Long> taskIds) {
        if (taskIds.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    taskIds.forEach(gradeTaskRunner::executeTask);
                }
            });
        } else {
            taskIds.forEach(gradeTaskRunner::executeTask);
        }
    }

    /** 为任务插入题目项；返回实际插入数量 */
    private int insertItems(GradeTask task, Submission submission, List<Long> questionIds) {
        List<AssignmentQuestion> snapshot = assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, task.getAssignmentId())
                        .orderByAsc(AssignmentQuestion::getSeq));
        Set<Long> wanted = questionIds == null ? null : new HashSet<>(questionIds);
        List<AnswerRecord> answers = answerRecordMapper.selectList(
                new LambdaQueryWrapper<AnswerRecord>()
                        .eq(AnswerRecord::getSubmissionId, submission.getId()));
        Map<Long, AnswerRecord> byQuestion = new HashMap<>();
        for (AnswerRecord a : answers) {
            byQuestion.put(a.getQuestionId(), a);
        }
        int count = 0;
        for (AssignmentQuestion aq : snapshot) {
            if (wanted != null && !wanted.contains(aq.getQuestionId())) {
                continue;
            }
            AnswerRecord record = byQuestion.get(aq.getQuestionId());
            GradeTaskItem item = new GradeTaskItem();
            item.setTaskId(task.getId());
            item.setQuestionId(aq.getQuestionId());
            item.setSeq(aq.getSeq());
            if (record == null) {
                item.setAnswerRecordId(0L);
                item.setStatus("SKIPPED");
                item.setErrorMessage("该提交无此题作答记录");
                gradeTaskItemMapper.insert(item);
                count++;
                continue;
            }
            item.setAnswerRecordId(record.getId());
            item.setStatus("PENDING");
            gradeTaskItemMapper.insert(item);
            // 预置真实检查节点，页面在开始前显示「待检查」
            gradeTaskRunner.initItemNodes(task.getId(), aq.getSeq());
            count++;
        }
        GradeTask upd = new GradeTask();
        upd.setId(task.getId());
        upd.setTotalItems(count);
        gradeTaskMapper.updateById(upd);
        return count;
    }

    /** 模型适用性校验：必须存在且启用，场景为 GRADE 或 GENERAL */
    private void validateModel(Long modelId) {
        LlmModel model = llmModelMapper.selectById(modelId);
        if (model == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型不存在");
        }
        if (model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "所选模型已停用");
        }
        if (!"GRADE".equals(model.getScene()) && !"GENERAL".equals(model.getScene())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "所选模型不适用于批改场景");
        }
    }

    /** 任务进度/结果视图（面板刷新后恢复查看） */
    public GradeTaskView view(Long taskId) {
        GradeTask task = requireOwnedTask(taskId);
        Submission submission = submissionMapper.selectById(task.getSubmissionId());
        Assignment assignment = assignmentMapper.selectById(task.getAssignmentId());
        User student = submission == null ? null : userMapper.selectById(submission.getStudentId());

        List<GradeTaskItem> items = gradeTaskItemMapper.selectList(
                new LambdaQueryWrapper<GradeTaskItem>()
                        .eq(GradeTaskItem::getTaskId, taskId)
                        .orderByAsc(GradeTaskItem::getSeq));
        Map<Long, Question> questions = items.isEmpty() ? Map.of()
                : questionMapper.selectBatchIds(items.stream().map(GradeTaskItem::getQuestionId).toList())
                .stream().collect(java.util.stream.Collectors.toMap(Question::getId, q -> q));
        Map<Long, AnswerRecord> records = items.isEmpty() ? Map.of()
                : answerRecordMapper.selectBatchIds(items.stream()
                        .map(GradeTaskItem::getAnswerRecordId).filter(id -> id != 0L).toList())
                .stream().collect(java.util.stream.Collectors.toMap(AnswerRecord::getId, r -> r));

        List<GradeTaskView.ItemView> itemViews = new ArrayList<>();
        for (GradeTaskItem item : items) {
            Question q = questions.get(item.getQuestionId());
            AnswerRecord record = records.get(item.getAnswerRecordId());
            AssignmentQuestion aq = assignmentQuestionMapper.selectOne(
                    new LambdaQueryWrapper<AssignmentQuestion>()
                            .eq(AssignmentQuestion::getAssignmentId, task.getAssignmentId())
                            .eq(AssignmentQuestion::getQuestionId, item.getQuestionId()));
            BigDecimal maxScore = aq != null && aq.getScore() != null ? aq.getScore() : BigDecimal.ZERO;
            BigDecimal currentScore = null;
            String currentStatus = null;
            boolean adjusted = false;
            if (record != null) {
                currentScore = record.getReviewedScore() != null ? record.getReviewedScore() : record.getScore();
                currentStatus = record.getGradeStatus();
                adjusted = record.getReviewedScore() != null;
            }
            itemViews.add(new GradeTaskView.ItemView(
                    item.getId(), item.getQuestionId(), item.getSeq(),
                    q == null ? null : q.getQuestionType(),
                    q == null ? null : brief(q.getStem()),
                    record == null ? null : record.getStudentAnswer(),
                    maxScore, currentScore, currentStatus, adjusted,
                    item.getStatus(), item.getScore(), item.getConfidence(),
                    item.getAnalysis(), item.getErrorMessage(),
                    item.getErrorCode(), item.getSecurityEventId()));
        }

        String modelName = null;
        if (task.getModelId() != null) {
            LlmModel m = llmModelMapper.selectById(task.getModelId());
            modelName = m == null ? null : m.getName();
        }
        return new GradeTaskView(
                task.getId(), task.getSubmissionId(), task.getAssignmentId(),
                task.getModelId(), modelName, task.getStatus(),
                task.getTotalItems(), task.getDoneItems(),
                task.getCreatedAt(), task.getUpdatedAt(),
                new GradeTaskView.SubmissionBrief(
                        task.getSubmissionId(),
                        submission == null ? null : submission.getAttemptNo(),
                        student == null ? null : student.getRealName(),
                        assignment == null ? null : assignment.getTitle()),
                itemViews,
                securityTraceService.list(AiSecurityTraceService.SCENE_GRADE,
                        AiSecurityTraceService.SUBJECT_GRADE_TASK, taskId));
    }

    /**
     * 按提交查询最新任务（面板重新打开/刷新后恢复进度查看）。
     * 仅返回属于当前教师有权限班级的最新一条任务；无任务返回空列表。
     */
    public List<GradeTaskView> latestBySubmissions(List<Long> submissionIds) {
        List<GradeTaskView> result = new ArrayList<>();
        for (Long submissionId : submissionIds) {
            GradeTask latest = null;
            try {
                latest = gradeTaskMapper.selectOne(new LambdaQueryWrapper<GradeTask>()
                        .eq(GradeTask::getSubmissionId, submissionId)
                        .orderByDesc(GradeTask::getId)
                        .last("LIMIT 1"));
            } catch (BusinessException e) {
                continue;
            }
            if (latest == null) {
                continue;
            }
            try {
                result.add(view(latest.getId()));
            } catch (BusinessException ignore) {
                // 无权限班级的任务跳过
            }
        }
        return result;
    }

    /** 失败题目单独重试：仅 FAILED 项可重试，成功题目不重复调用 */
    @Transactional
    public void retryItem(Long itemId) {
        GradeTaskItem item = gradeTaskItemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "批改任务项不存在");
        }
        GradeTask task = requireOwnedTask(item.getTaskId());
        if ("APPLIED".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "任务结果已被采用，无法重试");
        }
        if (!"FAILED".equals(item.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅失败的题目可重试");
        }
        // updateById 不写 null 字段，error_message 需用 UpdateWrapper 显式置空，避免重试成功后残留旧错误信息
        gradeTaskItemMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<GradeTaskItem>()
                .eq(GradeTaskItem::getId, itemId)
                .set(GradeTaskItem::getStatus, "PENDING")
                .set(GradeTaskItem::getErrorMessage, null)
                .set(GradeTaskItem::getErrorCode, null)
                .set(GradeTaskItem::getSecurityEventId, null));
        // 重试时清理该题旧检查结论并按当前流程重新记录
        securityTraceService.resetItem(AiSecurityTraceService.SCENE_GRADE,
                AiSecurityTraceService.SUBJECT_GRADE_TASK, task.getId(), item.getSeq());
        gradeTaskRunner.initItemNodes(task.getId(), item.getSeq());

        GradeTask taskUpdate = new GradeTask();
        taskUpdate.setId(task.getId());
        taskUpdate.setStatus("RUNNING");
        gradeTaskMapper.updateById(taskUpdate);
        triggerAfterCommit(List.of(task.getId()));
    }

    /**
     * 教师确认采用批改结果：仅写回选中且已完成（DONE）的题目。
     * 教师已人工调整（reviewed_score 非空）的题目跳过，不自动覆盖，返回差异说明。
     * 采用后重算提交总分。
     */
    @Transactional
    public Map<String, Object> apply(Long taskId, GradeTaskApplyRequest request) {
        GradeTask task = requireOwnedTask(taskId);
        if (!"COMPLETED".equals(task.getStatus()) && !"PARTIAL".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "任务尚未完成，暂不能采用结果");
        }
        Set<Long> wanted = request.questionIds() == null || request.questionIds().isEmpty()
                ? null : new HashSet<>(request.questionIds());
        List<GradeTaskItem> items = gradeTaskItemMapper.selectList(
                new LambdaQueryWrapper<GradeTaskItem>().eq(GradeTaskItem::getTaskId, taskId));

        List<Long> applied = new ArrayList<>();
        List<Long> skippedProtected = new ArrayList<>();
        List<Map<String, Object>> skippedOther = new ArrayList<>();
        for (GradeTaskItem item : items) {
            if (wanted != null && !wanted.contains(item.getQuestionId())) {
                continue;
            }
            if (!"DONE".equals(item.getStatus())) {
                String reason = switch (item.getStatus()) {
                    case "BLOCKED" -> "该题因安全拦截未提交 AI，请修改作答或人工处理";
                    case "REVIEW" -> "该题待人工复核，AI 结果未采用";
                    case "FAILED" -> "批改失败，请先重试";
                    default -> "该题未完成批改";
                };
                skippedOther.add(Map.of("questionId", item.getQuestionId(), "reason", reason));
                continue;
            }
            AnswerRecord record = answerRecordMapper.selectById(item.getAnswerRecordId());
            if (record == null) {
                skippedOther.add(Map.of("questionId", item.getQuestionId(), "reason", "作答记录不存在"));
                continue;
            }
            // 对象级校验：只能采用属于本任务提交的作答，防止伪造任务项覆盖他人成绩
            if (!task.getSubmissionId().equals(record.getSubmissionId())) {
                skippedOther.add(Map.of("questionId", item.getQuestionId(), "reason", "作答归属校验失败，已拒绝"));
                continue;
            }
            if (record.getReviewedScore() != null) {
                // 成绩保护：教师人工调整过的不自动覆盖
                skippedProtected.add(item.getQuestionId());
                continue;
            }
            AnswerRecord update = new AnswerRecord();
            update.setId(record.getId());
            update.setScore(item.getScore());
            update.setConfidence(item.getConfidence());
            update.setAiAnalysis(item.getAnalysis());
            update.setGradeStatus("GRADED");
            answerRecordMapper.updateById(update);
            if (item.getErrorTagsJson() != null) {
                try {
                    gradingService.saveErrorTags(record.getId(),
                            objectMapper.readValue(item.getErrorTagsJson(), Object.class));
                } catch (Exception ignore) {
                    // 错因标签解析失败不影响成绩采用
                }
            }
            applied.add(item.getQuestionId());
            // 「待应用」节点更新为真实采用结果
            recordApplyNode(taskId, item.getSeq());
        }
        if (!applied.isEmpty()) {
            gradingService.recalcTotal(task.getSubmissionId());
            GradeTask done = new GradeTask();
            done.setId(taskId);
            done.setStatus("APPLIED");
            gradeTaskMapper.updateById(done);
        }
        return Map.of("appliedQuestionIds", applied,
                "skippedProtected", skippedProtected,
                "skippedOther", skippedOther);
    }

    /** 记录「待应用」节点的真实结果（教师已确认采用该题成绩） */
    private void recordApplyNode(Long taskId, int seq) {
        AiSecurityTrace trace = AiSecurityTrace.open(seq);
        try {
            AiSecurityTrace.pass("APPLY", "待应用", "教师已确认采用该题成绩");
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_GRADE,
                    AiSecurityTraceService.SUBJECT_GRADE_TASK, taskId, trace.snapshot());
        } finally {
            AiSecurityTrace.close(trace);
        }
    }

    private GradeTask requireOwnedTask(Long taskId) {
        GradeTask task = gradeTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "批改任务不存在");
        }
        Assignment assignment = assignmentMapper.selectById(task.getAssignmentId());
        if (assignment == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "作业不存在");
        }
        // 对象级授权：任务归属教师本人；同时仍要求教师任课该班
        if (!Objects.equals(task.getTeacherId(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED,
                    "该批改任务不属于当前账号");
        }
        try {
            classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        } catch (BusinessException e) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED,
                    "该批改任务不属于当前账号可访问的班级");
        }
        return task;
    }

    private String brief(String stem) {
        if (stem == null) {
            return null;
        }
        return stem.length() > 40 ? stem.substring(0, 40) + "…" : stem;
    }
}
