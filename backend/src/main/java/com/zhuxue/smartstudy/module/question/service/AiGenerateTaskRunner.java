package com.zhuxue.smartstudy.module.question.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.module.question.dto.AiDraftOutcome;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewRequest;
import com.zhuxue.smartstudy.module.question.entity.AiGenerateTask;
import com.zhuxue.smartstudy.module.question.entity.AiGenerateTaskItem;
import com.zhuxue.smartstudy.module.question.mapper.AiGenerateTaskItemMapper;
import com.zhuxue.smartstudy.module.question.mapper.AiGenerateTaskMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 出题任务异步执行器（独立 Bean，避免 @Async 自调用失效）。
 * 逐题串行真实调用模型：每题开始前置 RUNNING、结束置 DONE/FAILED 并落库，
 * 前端轮询即可看到真实的「第 N 题生成中」进度（不使用定时器伪造）。
 * 关闭前端面板或刷新页面不影响执行；已成功的题目重跑时不会重复调用模型。
 */
@Component
public class AiGenerateTaskRunner {

    private static final Logger log = LoggerFactory.getLogger(AiGenerateTaskRunner.class);

    private static final List<AiSecurityTraceService.NodeDef> ITEM_NODES = List.of(
            new AiSecurityTraceService.NodeDef("AUTHZ", "权限与输入检查"),
            new AiSecurityTraceService.NodeDef("INPUT", "题干/选项/答案/知识点检查"),
            new AiSecurityTraceService.NodeDef("AI_CALL", "AI 生成"),
            new AiSecurityTraceService.NodeDef("OUTPUT_FILTER", "输出内容过滤"),
            new AiSecurityTraceService.NodeDef("OUTPUT", "结果校验"));

    private final AiGenerateTaskMapper taskMapper;
    private final AiGenerateTaskItemMapper itemMapper;
    private final QuestionService questionService;
    private final ObjectMapper objectMapper;
    private final SecurityEventService securityEventService;
    private final AiSecurityTraceService securityTraceService;

    public AiGenerateTaskRunner(AiGenerateTaskMapper taskMapper,
                                AiGenerateTaskItemMapper itemMapper,
                                QuestionService questionService,
                                ObjectMapper objectMapper,
                                SecurityEventService securityEventService,
                                AiSecurityTraceService securityTraceService) {
        this.taskMapper = taskMapper;
        this.itemMapper = itemMapper;
        this.questionService = questionService;
        this.objectMapper = objectMapper;
        this.securityEventService = securityEventService;
        this.securityTraceService = securityTraceService;
    }

    /** 任务创建/重试时预置检查节点，页面先显示「待检查」 */
    public void initItemNodes(Long taskId, int itemSeq) {
        securityTraceService.initNodes(AiSecurityTraceService.SCENE_QUESTION_GEN,
                AiSecurityTraceService.SUBJECT_AI_GENERATE_TASK, taskId, itemSeq, ITEM_NODES);
    }

    /** 执行一个出题任务：逐题真实调用模型，每题结果立即落库 */
    @Async("aiGenerateExecutor")
    public void executeTask(Long taskId) {
        AiGenerateTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        List<AiGenerateTaskItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<AiGenerateTaskItem>()
                        .eq(AiGenerateTaskItem::getTaskId, taskId)
                        .orderByAsc(AiGenerateTaskItem::getSeq));
        if (items.isEmpty()) {
            finishTask(taskId);
            return;
        }

        AiGenerateTask running = new AiGenerateTask();
        running.setId(taskId);
        running.setStatus("RUNNING");
        taskMapper.updateById(running);

        AiGeneratePreviewRequest request;
        QuestionService.AiGenerateSource source;
        try {
            request = objectMapper.readValue(task.getRequestJson(), AiGeneratePreviewRequest.class);
            source = questionService.resolveSourceForTask(request);
        } catch (Exception e) {
            String msg = brief(e.getMessage() == null ? "母题解析失败" : e.getMessage());
            for (AiGenerateTaskItem item : items) {
                if (!"DONE".equals(item.getStatus())) {
                    itemFailed(item.getId(), msg, "AI_UNAVAILABLE", null);
                }
            }
            AiGenerateTask failed = new AiGenerateTask();
            failed.setId(taskId);
            failed.setStatus("FAILED");
            failed.setErrorMsg(msg);
            taskMapper.updateById(failed);
            return;
        }

        Integer rangeMin = request.difficultyRange() == null ? null : request.difficultyRange().min();
        Integer rangeMax = request.difficultyRange() == null ? null : request.difficultyRange().max();
        int done = (int) items.stream()
                .filter(i -> "DONE".equals(i.getStatus()) || "FAILED".equals(i.getStatus())).count();
        List<String> taskWarnings = new ArrayList<>();

        for (AiGenerateTaskItem item : items) {
            if ("DONE".equals(item.getStatus())) {
                continue; // 已成功的题目不重复调用模型
            }
            done += runItem(item, source, request.modelId(), rangeMin, rangeMax, taskWarnings);
            updateDoneItems(taskId, done);
        }
        saveWarnings(taskId, taskWarnings);
        finishTask(taskId);
    }

    /** 校验类提示（如难度回退）落库，供前端如实展示 */
    private void saveWarnings(Long taskId, List<String> warnings) {
        if (warnings.isEmpty()) {
            return;
        }
        try {
            AiGenerateTask update = new AiGenerateTask();
            update.setId(taskId);
            update.setWarningsJson(objectMapper.writeValueAsString(warnings));
            taskMapper.updateById(update);
        } catch (Exception ignore) {
            // 提示写入失败不影响任务结果
        }
    }

    /** 执行单题：置 RUNNING → 调用模型 → 置 DONE/FAILED 并写入结果/原因与安全检查轨迹 */
    private int runItem(AiGenerateTaskItem item, QuestionService.AiGenerateSource source,
                        Long modelId, Integer rangeMin, Integer rangeMax, List<String> taskWarnings) {
        AiGenerateTaskItem started = new AiGenerateTaskItem();
        started.setId(item.getId());
        started.setStatus("RUNNING");
        started.setStartedAt(LocalDateTime.now());
        itemMapper.updateById(started);

        AiSecurityTrace trace = AiSecurityTrace.open(item.getSeq());
        try {
            // 母题权限在任务创建时已校验；异步线程只读取任务快照，不依赖登录上下文
            AiSecurityTrace.pass("AUTHZ", "权限与输入检查", "母题可见性与教师权限已在创建任务时校验");
            List<String> warnings = new ArrayList<>();
            AiDraftOutcome outcome = questionService.generateOneDraft(source, modelId, rangeMin, rangeMax, warnings);
            taskWarnings.addAll(warnings);
            AiGenerateTaskItem ok = new AiGenerateTaskItem();
            ok.setId(item.getId());
            ok.setStatus("DONE");
            ok.setSubject(outcome.draft().subject());
            ok.setQuestionType(outcome.draft().questionType());
            ok.setDraftJson(wrapDraft(outcome));
            ok.setFinishedAt(LocalDateTime.now());
            itemMapper.updateById(ok);
            // updateById 不写 null，显式清空失败原因（重试成功后不残留旧错误）
            itemMapper.update(null, new LambdaUpdateWrapper<AiGenerateTaskItem>()
                    .eq(AiGenerateTaskItem::getId, item.getId())
                    .set(AiGenerateTaskItem::getErrorMessage, null)
                    .set(AiGenerateTaskItem::getErrorCode, null)
                    .set(AiGenerateTaskItem::getSecurityEventId, null));
            if (outcome.demo()) {
                AiGenerateTask demo = new AiGenerateTask();
                demo.setId(item.getTaskId());
                demo.setDemoMode(1);
                taskMapper.updateById(demo);
            }
            return 1;
        } catch (BusinessException e) {
            String msg = brief(e.getMessage() == null ? "生成失败" : e.getMessage());
            Long eventId = e.getEventId();
            itemFailed(item.getId(), msg, e.getErrorCode().name(), eventId);
            if (eventId == null) {
                // 非安全拦截（超时/不可用）：单独记录任务失败事件，与安全拦截区分
                Long recorded = securityEventService.record(
                        SecurityEventService.MODULE_MODEL, "AI_TASK_ITEM_FAILED",
                        e.getErrorCode().name(), "MEDIUM", "MANUAL", "FAILED",
                        "AI_GENERATE_TASK", item.getTaskId(),
                        "AI 出题第 " + item.getSeq() + " 题失败，已保留待处理：" + msg);
                itemMapper.update(null, new LambdaUpdateWrapper<AiGenerateTaskItem>()
                        .eq(AiGenerateTaskItem::getId, item.getId())
                        .set(AiGenerateTaskItem::getSecurityEventId, recorded));
            }
            log.warn("AI 出题任务项失败 taskId={} seq={} code={} err={}",
                    item.getTaskId(), item.getSeq(), e.getErrorCode().name(), msg);
            return 1;
        } catch (Exception e) {
            String msg = brief(e.getMessage() == null ? "生成失败" : e.getMessage());
            itemFailed(item.getId(), msg, "AI_UNAVAILABLE", null);
            Long eventId = securityEventService.record(
                    SecurityEventService.MODULE_MODEL, "AI_TASK_ITEM_FAILED", "AI_OUTPUT_INVALID",
                    "MEDIUM", "MANUAL", "FAILED",
                    "AI_GENERATE_TASK", item.getTaskId(),
                    "AI 出题第 " + item.getSeq() + " 题失败，已保留待处理（不自动记为成功）：" + msg);
            itemMapper.update(null, new LambdaUpdateWrapper<AiGenerateTaskItem>()
                    .eq(AiGenerateTaskItem::getId, item.getId())
                    .set(AiGenerateTaskItem::getSecurityEventId, eventId));
            log.warn("AI 出题任务项失败 taskId={} seq={} err={}", item.getTaskId(), item.getSeq(), msg);
            return 1;
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_QUESTION_GEN,
                    AiSecurityTraceService.SUBJECT_AI_GENERATE_TASK, item.getTaskId(), trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /** 存 draft + demo 标记（用于任务级演示模式汇总） */
    private String wrapDraft(AiDraftOutcome outcome) {
        try {
            return objectMapper.writeValueAsString(
                    new com.zhuxue.smartstudy.module.question.dto.AiDraftPayload(outcome.draft(), outcome.demo()));
        } catch (Exception e) {
            return null;
        }
    }

    private void itemFailed(Long itemId, String message, String errorCode, Long eventId) {
        AiGenerateTaskItem failed = new AiGenerateTaskItem();
        failed.setId(itemId);
        failed.setStatus("FAILED");
        failed.setErrorMessage(message);
        failed.setErrorCode(errorCode);
        failed.setSecurityEventId(eventId);
        failed.setFinishedAt(LocalDateTime.now());
        itemMapper.updateById(failed);
    }
    private void updateDoneItems(Long taskId, int done) {
        AiGenerateTask update = new AiGenerateTask();
        update.setId(taskId);
        update.setDoneItems(done);
        taskMapper.updateById(update);
    }

    /** 收尾：全 DONE=COMPLETED，全 FAILED=FAILED，混合=PARTIAL */
    private void finishTask(Long taskId) {
        List<AiGenerateTaskItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<AiGenerateTaskItem>().eq(AiGenerateTaskItem::getTaskId, taskId));
        long failed = items.stream().filter(i -> "FAILED".equals(i.getStatus())).count();
        long ok = items.stream().filter(i -> "DONE".equals(i.getStatus())).count();
        AiGenerateTask update = new AiGenerateTask();
        update.setId(taskId);
        update.setDoneItems((int) (ok + failed));
        if (ok == 0 && failed > 0) {
            update.setStatus("FAILED");
        } else if (failed > 0) {
            update.setStatus("PARTIAL");
        } else {
            update.setStatus("COMPLETED");
        }
        taskMapper.updateById(update);
    }

    private String brief(String message) {
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
