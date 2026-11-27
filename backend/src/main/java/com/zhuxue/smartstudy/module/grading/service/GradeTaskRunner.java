package com.zhuxue.smartstudy.module.grading.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.service.GradingService;
import com.zhuxue.smartstudy.module.grading.dto.ParsedGrade;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.entity.GradeTask;
import com.zhuxue.smartstudy.module.grading.entity.GradeTaskItem;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.grading.mapper.GradeTaskItemMapper;
import com.zhuxue.smartstudy.module.grading.mapper.GradeTaskMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * V2.11 批改任务异步执行器（独立 Bean，避免 @Async 自调用失效）。
 * 通过 gradingExecutor（2 并发）控制全局批改并发；逐题执行，进度实时落库，
 * 关闭前端面板不影响任务执行，重新查询即可恢复进度展示。
 * 已成功（DONE）的题目不重复调用；失败题目支持单独重试。
 * <p>
 * 每道题都会记录真实的安全检查轨迹（数据外发 → 指令检查 → 模型调用 → 结果校验）：
 * 被拦截的题目状态为 BLOCKED，结果不合法的题目状态为 REVIEW，
 * 其他题继续处理，已有成绩不被覆盖。
 */
@Component
public class GradeTaskRunner {

    private static final Logger log = LoggerFactory.getLogger(GradeTaskRunner.class);

    private static final List<AiSecurityTraceService.NodeDef> ITEM_NODES = List.of(
            new AiSecurityTraceService.NodeDef("AUTHZ", "作答权限检查"),
            new AiSecurityTraceService.NodeDef("DATA", "数据外发与脱敏"),
            new AiSecurityTraceService.NodeDef("INPUT", "指令与材料检查"),
            new AiSecurityTraceService.NodeDef("AI_CALL", "AI 批改"),
            new AiSecurityTraceService.NodeDef("OUTPUT_FILTER", "输出内容过滤"),
            new AiSecurityTraceService.NodeDef("OUTPUT", "分值校验"),
            new AiSecurityTraceService.NodeDef("APPLY", "待应用"));

    private final GradeTaskMapper gradeTaskMapper;
    private final GradeTaskItemMapper gradeTaskItemMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final QuestionMapper questionMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final GradingService gradingService;
    private final ObjectMapper objectMapper;
    private final SecurityEventService securityEventService;
    private final AiSecurityTraceService securityTraceService;

    public GradeTaskRunner(GradeTaskMapper gradeTaskMapper,
                           GradeTaskItemMapper gradeTaskItemMapper,
                           AnswerRecordMapper answerRecordMapper,
                           QuestionMapper questionMapper,
                           AssignmentQuestionMapper assignmentQuestionMapper,
                           GradingService gradingService,
                           ObjectMapper objectMapper,
                           SecurityEventService securityEventService,
                           AiSecurityTraceService securityTraceService) {
        this.gradeTaskMapper = gradeTaskMapper;
        this.gradeTaskItemMapper = gradeTaskItemMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.questionMapper = questionMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.gradingService = gradingService;
        this.objectMapper = objectMapper;
        this.securityEventService = securityEventService;
        this.securityTraceService = securityTraceService;
    }

    /**
     * 执行一个批改任务：逐题调用（主观题走统一模型网关，客观题本地规则判分），
     * 结果写入 grade_task_item；任何单题失败不影响其他题（FAILED 可单独重试）。
     * 只有真实出结果的题目才计入 done_items 完成计数（不使用定时器伪造进度）。
     */
    @Async("gradingExecutor")
    public void executeTask(Long taskId) {
        GradeTask task = gradeTaskMapper.selectById(taskId);
        if (task == null || "APPLIED".equals(task.getStatus())) {
            return;
        }
        List<GradeTaskItem> items = gradeTaskItemMapper.selectList(
                new LambdaQueryWrapper<GradeTaskItem>()
                        .eq(GradeTaskItem::getTaskId, taskId)
                        .orderByAsc(GradeTaskItem::getSeq));
        if (items.isEmpty()) {
            GradeTask empty = new GradeTask();
            empty.setId(taskId);
            empty.setStatus("COMPLETED");
            gradeTaskMapper.updateById(empty);
            return;
        }
        GradeTask running = new GradeTask();
        running.setId(taskId);
        running.setStatus("RUNNING");
        gradeTaskMapper.updateById(running);

        Map<Long, Question> questions = questionMapper.selectBatchIds(
                        items.stream().map(GradeTaskItem::getQuestionId).toList())
                .stream().collect(Collectors.toMap(Question::getId, Function.identity()));

        int done = 0;
        for (GradeTaskItem item : items) {
            if ("DONE".equals(item.getStatus()) || "SKIPPED".equals(item.getStatus())) {
                done++; // 已成功的题目不重复调用
                continue;
            }
            done += gradeItem(task, item, questions.get(item.getQuestionId()));
            updateDoneItems(taskId, done);
        }
        finishTask(taskId);
    }

    /** 执行单题批改并落库任务项结果；返回 1 表示该题已出结果（DONE/BLOCKED/REVIEW/FAILED） */
    private int gradeItem(GradeTask task, GradeTaskItem item, Question question) {
        GradeTaskItem update = new GradeTaskItem();
        update.setId(item.getId());
        update.setStatus("RUNNING");
        gradeTaskItemMapper.updateById(update);

        AnswerRecord record = answerRecordMapper.selectById(item.getAnswerRecordId());
        if (record == null || question == null) {
            AiSecurityTrace missingTrace = AiSecurityTrace.open(item.getSeq());
            try {
                AiSecurityTrace.failed("AUTHZ", "作答权限检查", "ANSWER_RECORD_MISSING",
                        "作答记录或题目不存在，未读取、未发送 AI", null);
                AiSecurityTrace.skipped("DATA", "数据外发与脱敏");
                AiSecurityTrace.skipped("INPUT", "指令与材料检查");
                AiSecurityTrace.skipped("AI_CALL", "AI 批改");
                AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                AiSecurityTrace.skipped("OUTPUT", "分值校验");
                AiSecurityTrace.skipped("APPLY", "待应用");
                securityTraceService.saveTrace(AiSecurityTraceService.SCENE_GRADE,
                        AiSecurityTraceService.SUBJECT_GRADE_TASK, task.getId(), missingTrace.snapshot());
            } finally {
                AiSecurityTrace.close(missingTrace);
            }
            itemFailed(item.getId(), "FAILED", null, null, "作答记录或题目不存在（可能已被清理）");
            return 1;
        }
        // 对象级校验：任务项关联的作答必须属于本任务对应的提交，防止伪造任务项读取他人作答
        if (!task.getSubmissionId().equals(record.getSubmissionId())) {
            Long eventId = securityEventService.record(SecurityEventService.MODULE_APP,
                    "ACCESS_DENIED", "AUTHZ_ANSWER_OWNERSHIP", "HIGH", "BLOCK", "BLOCKED",
                    "GRADE_TASK", task.getId(),
                    "批改任务项关联的作答不属于该提交，已拒绝并保留原成绩");
            AiSecurityTrace deniedTrace = AiSecurityTrace.open(item.getSeq());
            try {
                AiSecurityTrace.blocked("AUTHZ", "作答权限检查", "AUTHZ_ANSWER_OWNERSHIP",
                        "作答记录不属于该批改任务，未读取、未发送 AI", eventId);
                AiSecurityTrace.skipped("DATA", "数据外发与脱敏");
                AiSecurityTrace.skipped("INPUT", "指令与材料检查");
                AiSecurityTrace.skipped("AI_CALL", "AI 批改");
                AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                AiSecurityTrace.skipped("OUTPUT", "分值校验");
                AiSecurityTrace.skipped("APPLY", "待应用");
                securityTraceService.saveTrace(AiSecurityTraceService.SCENE_GRADE,
                        AiSecurityTraceService.SUBJECT_GRADE_TASK, task.getId(), deniedTrace.snapshot());
            } finally {
                AiSecurityTrace.close(deniedTrace);
            }
            itemFailed(item.getId(), "BLOCKED", "RESOURCE_ACCESS_DENIED", eventId,
                    "作答记录不属于该批改任务，已拒绝");
            return 1;
        }
        BigDecimal maxScore = answerMaxScore(task.getAssignmentId(), item.getQuestionId());
        AiSecurityTrace trace = AiSecurityTrace.open(item.getSeq());
        try {
            AiSecurityTrace.pass("AUTHZ", "作答权限检查",
                    "作答属于本任务提交，教师具备班级权限");
            ParsedGrade parsed;
            if (GradingService.OBJECTIVE_TYPES.contains(question.getQuestionType())) {
                // 客观题：本地规则判分，不消耗大模型调用
                AiSecurityTrace.pass("DATA", "数据外发与脱敏", "客观题本地判分，不发送给模型");
                AiSecurityTrace.pass("INPUT", "指令与材料检查", "客观题本地判分，不发送给模型");
                AiSecurityTrace.skipped("AI_CALL", "AI 批改");
                AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                BigDecimal score = gradingService.objectiveScore(question, record.getStudentAnswer(), maxScore);
                parsed = new ParsedGrade(score, BigDecimal.ONE,
                        score.compareTo(maxScore) == 0 ? "客观题自动判分：正确" : "客观题自动判分：错误", null);
                AiSecurityTrace.pass("OUTPUT", "分值校验", "客观题按标准答案本地比对完成");
            } else {
                parsed = gradingService.gradeSubjective(question, record.getStudentAnswer(), maxScore, task.getModelId());
            }
            GradeTaskItem ok = new GradeTaskItem();
            ok.setId(item.getId());
            ok.setStatus("DONE");
            ok.setScore(parsed.score());
            ok.setConfidence(parsed.confidence());
            ok.setAnalysis(parsed.analysis());
            try {
                ok.setErrorTagsJson(parsed.errorTags() == null ? null
                        : objectMapper.writeValueAsString(parsed.errorTags()));
            } catch (Exception ignore) {
                ok.setErrorTagsJson(null);
            }
            ok.setGradedAt(LocalDateTime.now());
            gradeTaskItemMapper.updateById(ok);
            // 结果已生成，等待教师确认采用（真实任务状态，不是伪造进度）
            AiSecurityTrace.record("APPLY", "待应用", AiSecurityTrace.Status.PENDING,
                    null, "结果已生成，等待教师确认采用", null);
            // 重试成功的题目清空旧的失败错误信息（updateById 不写 null 字段，需显式置空）
            gradeTaskItemMapper.update(null, new LambdaUpdateWrapper<GradeTaskItem>()
                    .eq(GradeTaskItem::getId, item.getId())
                    .set(GradeTaskItem::getErrorMessage, null)
                    .set(GradeTaskItem::getErrorCode, null)
                    .set(GradeTaskItem::getSecurityEventId, null));
            return 1;
        } catch (BusinessException e) {
            ErrorCode code = e.getErrorCode();
            String status = itemStatusOf(code);
            String msg = brief(e.getMessage() == null ? defaultReason(code) : e.getMessage());
            itemFailed(item.getId(), status, code.name(), e.getEventId(), msg);
            // 前置步骤拦截后，后续步骤如实标记「未执行」，避免页面出现悬空的待检查
            switch (code) {
                case AI_INPUT_BLOCKED -> {
                    AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                    AiSecurityTrace.skipped("OUTPUT", "分值校验");
                    AiSecurityTrace.skipped("APPLY", "待应用");
                }
                case DATA_EXPORT_BLOCKED -> {
                    AiSecurityTrace.skipped("AI_CALL", "AI 批改");
                    AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                    AiSecurityTrace.skipped("OUTPUT", "分值校验");
                    AiSecurityTrace.skipped("APPLY", "待应用");
                }
                case AI_OUTPUT_INVALID -> AiSecurityTrace.skipped("APPLY", "待应用");
                default -> {
                    AiSecurityTrace.skipped("OUTPUT_FILTER", "输出内容过滤");
                    AiSecurityTrace.skipped("OUTPUT", "分值校验");
                    AiSecurityTrace.skipped("APPLY", "待应用");
                }
            }
            if (e.getEventId() == null) {
                // 非安全类失败（超时/不可用）：记录真实任务失败事件，与安全拦截区分
                Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                        "AI_TASK_ITEM_FAILED", code.name(), "MEDIUM", "MANUAL", "FAILED",
                        "GRADE_TASK", task.getId(),
                        "AI 批改第 " + item.getSeq() + " 题失败，保留待处理（不自动记零分）：" + msg);
                gradeTaskItemMapper.update(null, new LambdaUpdateWrapper<GradeTaskItem>()
                        .eq(GradeTaskItem::getId, item.getId())
                        .set(GradeTaskItem::getSecurityEventId, eventId));
            }
            log.warn("批改任务项失败 taskId={} itemId={} code={} err={}",
                    task.getId(), item.getId(), code.name(), msg);
            return 1;
        } catch (Exception e) {
            String msg = brief(e.getMessage() == null ? "批改失败" : e.getMessage());
            itemFailed(item.getId(), "FAILED", null, null, msg);
            AiSecurityTrace.skipped("APPLY", "待应用");
            Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                    "AI_TASK_ITEM_FAILED", "AI_GRADE_OUTPUT_INVALID", "MEDIUM", "MANUAL", "FAILED",
                    "GRADE_TASK", task.getId(),
                    "AI 批改第 " + item.getSeq() + " 题失败，保留待教师处理（不自动记零分）：" + msg);
            gradeTaskItemMapper.update(null, new LambdaUpdateWrapper<GradeTaskItem>()
                    .eq(GradeTaskItem::getId, item.getId())
                    .set(GradeTaskItem::getSecurityEventId, eventId));
            log.warn("批改任务项失败 taskId={} itemId={} err={}", task.getId(), item.getId(), msg);
            return 1;
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_GRADE,
                    AiSecurityTraceService.SUBJECT_GRADE_TASK, task.getId(), trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /** 预置节点（任务创建时调用，页面先显示「待检查」） */
    public void initItemNodes(Long taskId, int itemSeq) {
        securityTraceService.initNodes(AiSecurityTraceService.SCENE_GRADE,
                AiSecurityTraceService.SUBJECT_GRADE_TASK, taskId, itemSeq, ITEM_NODES);
    }

    /** 安全类原因 → 任务项状态：拦截为 BLOCKED，结果/数据需人工处理为 REVIEW */
    private String itemStatusOf(ErrorCode code) {
        return switch (code) {
            case AI_INPUT_BLOCKED -> "BLOCKED";
            case AI_OUTPUT_INVALID, DATA_EXPORT_BLOCKED -> "REVIEW";
            default -> "FAILED";
        };
    }

    private String defaultReason(ErrorCode code) {
        return switch (code) {
            case AI_INPUT_BLOCKED -> "作答包含风险指令，未提交给 AI";
            case AI_OUTPUT_INVALID -> "AI 评分结果未通过校验";
            case DATA_EXPORT_BLOCKED -> "作答包含需要人工处理的信息，未发送给 AI";
            default -> "批改失败";
        };
    }

    /** 分值来自作业题目快照（assignment_question.score） */
    private BigDecimal answerMaxScore(Long assignmentId, Long questionId) {
        AssignmentQuestion aq = assignmentQuestionMapper.selectOne(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, assignmentId)
                        .eq(AssignmentQuestion::getQuestionId, questionId));
        return aq != null && aq.getScore() != null ? aq.getScore() : BigDecimal.ZERO;
    }

    private void itemFailed(Long itemId, String status, String errorCode, Long eventId, String message) {
        GradeTaskItem failed = new GradeTaskItem();
        failed.setId(itemId);
        failed.setStatus(status);
        failed.setErrorMessage(message);
        failed.setErrorCode(errorCode);
        failed.setSecurityEventId(eventId);
        gradeTaskItemMapper.updateById(failed);
    }

    private void updateDoneItems(Long taskId, int done) {
        GradeTask update = new GradeTask();
        update.setId(taskId);
        update.setDoneItems(done);
        gradeTaskMapper.updateById(update);
    }

    /** 任务收尾：按最新题目状态统计，全 DONE=COMPLETED，混合/待复核=PARTIAL，全失败=FAILED */
    private void finishTask(Long taskId) {
        List<GradeTaskItem> items = gradeTaskItemMapper.selectList(
                new LambdaQueryWrapper<GradeTaskItem>().eq(GradeTaskItem::getTaskId, taskId));
        long failed = items.stream()
                .filter(i -> "FAILED".equals(i.getStatus()) || "BLOCKED".equals(i.getStatus())).count();
        long ok = items.stream().filter(i -> "DONE".equals(i.getStatus())).count();
        long settled = items.stream().filter(i -> "DONE".equals(i.getStatus())
                || "FAILED".equals(i.getStatus()) || "BLOCKED".equals(i.getStatus())
                || "REVIEW".equals(i.getStatus()) || "SKIPPED".equals(i.getStatus())).count();
        GradeTask update = new GradeTask();
        update.setId(taskId);
        update.setDoneItems((int) settled);
        if (ok == 0 && failed > 0) {
            update.setStatus("FAILED");
        } else if (failed > 0 || settled < items.size() || ok < items.size()) {
            update.setStatus("PARTIAL");
        } else {
            update.setStatus("COMPLETED");
        }
        gradeTaskMapper.updateById(update);
    }

    private String brief(String message) {
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
