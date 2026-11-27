package com.zhuxue.smartstudy.module.question.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import com.zhuxue.smartstudy.module.question.dto.AiDraftPayload;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewRequest;
import com.zhuxue.smartstudy.module.question.dto.AiGenerateTaskView;
import com.zhuxue.smartstudy.module.question.dto.AiQuestionDraft;
import com.zhuxue.smartstudy.module.question.entity.AiGenerateTask;
import com.zhuxue.smartstudy.module.question.entity.AiGenerateTaskItem;
import com.zhuxue.smartstudy.module.question.mapper.AiGenerateTaskItemMapper;
import com.zhuxue.smartstudy.module.question.mapper.AiGenerateTaskMapper;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.ratelimit.AiRateLimitGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 出题异步任务管理（V2.11）：
 * 创建（校验母题并冻结请求快照）→ 异步逐题生成（AiGenerateTaskRunner）→ 进度查询（前端轮询）
 * → 失败单题重试。任务在服务端执行，关闭面板/刷新页面不影响。
 */
@Service
public class AiGenerateTaskService {

    private final AiGenerateTaskMapper taskMapper;
    private final AiGenerateTaskItemMapper itemMapper;
    private final QuestionService questionService;
    private final AiGenerateTaskRunner taskRunner;
    private final LlmModelMapper llmModelMapper;
    private final AiRateLimitGuard aiRateLimitGuard;
    private final ObjectMapper objectMapper;
    private final AiSecurityTraceService securityTraceService;

    public AiGenerateTaskService(AiGenerateTaskMapper taskMapper,
                                 AiGenerateTaskItemMapper itemMapper,
                                 QuestionService questionService,
                                 AiGenerateTaskRunner taskRunner,
                                 LlmModelMapper llmModelMapper,
                                 AiRateLimitGuard aiRateLimitGuard,
                                 ObjectMapper objectMapper,
                                 AiSecurityTraceService securityTraceService) {
        this.taskMapper = taskMapper;
        this.itemMapper = itemMapper;
        this.questionService = questionService;
        this.taskRunner = taskRunner;
        this.llmModelMapper = llmModelMapper;
        this.aiRateLimitGuard = aiRateLimitGuard;
        this.objectMapper = objectMapper;
        this.securityTraceService = securityTraceService;
    }

    /**
     * 创建出题任务：校验母题/模型 → 触发限流 → 写入任务与逐题条目（全部 PENDING）→
     * 事务提交后异步逐题执行。返回任务 ID；同教师存在进行中任务时直接复用（防重复提交）。
     */
    @Transactional
    public Long create(AiGeneratePreviewRequest request) {
        Long teacherId = SecurityUtils.currentUserId();
        validateModel(request.modelId());
        // 创建时就校验母题（变式题限制/知识点），避免创建出注定失败的任务
        questionService.resolveSource(request);
        aiRateLimitGuard.acquire();

        // 防重复：同一母题存在进行中任务时直接复用（不重复创建、不重复消耗模型）
        LambdaQueryWrapper<AiGenerateTask> existingQuery = new LambdaQueryWrapper<AiGenerateTask>()
                .eq(AiGenerateTask::getTeacherId, teacherId)
                .in(AiGenerateTask::getStatus, "PENDING", "RUNNING")
                .orderByDesc(AiGenerateTask::getId)
                .last("LIMIT 1");
        if (request.sourceQuestionId() != null) {
            existingQuery.eq(AiGenerateTask::getSourceQuestionId, request.sourceQuestionId());
        } else {
            existingQuery.isNull(AiGenerateTask::getSourceQuestionId);
        }
        AiGenerateTask existing = taskMapper.selectOne(existingQuery);
        if (existing != null) {
            return existing.getId();
        }

        AiGenerateTask task = new AiGenerateTask();
        task.setTeacherId(teacherId);
        task.setSourceQuestionId(request.sourceQuestionId());
        task.setModelId(request.modelId());
        task.setStatus("PENDING");
        task.setTotalItems(request.count());
        task.setDoneItems(0);
        task.setDemoMode(0);
        task.setRequestJson(writeJson(request));
        taskMapper.insert(task);

        for (int i = 1; i <= request.count(); i++) {
            AiGenerateTaskItem item = new AiGenerateTaskItem();
            item.setTaskId(task.getId());
            item.setSeq(i);
            item.setStatus("PENDING");
            itemMapper.insert(item);
            // 真实检查节点先置为「待检查」，轮询时随执行结果更新
            taskRunner.initItemNodes(task.getId(), i);
        }

        Long taskId = task.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    taskRunner.executeTask(taskId);
                }
            });
        } else {
            taskRunner.executeTask(taskId);
        }
        return taskId;
    }

    /** 任务进度与结果（前端轮询；每题状态为服务端真实状态） */
    public AiGenerateTaskView view(Long taskId) {
        AiGenerateTask task = requireOwnedTask(taskId);
        List<AiGenerateTaskItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<AiGenerateTaskItem>()
                        .eq(AiGenerateTaskItem::getTaskId, taskId)
                        .orderByAsc(AiGenerateTaskItem::getSeq));

        List<AiGenerateTaskView.Item> itemViews = new ArrayList<>();
        for (AiGenerateTaskItem item : items) {
            AiQuestionDraft draft = parseDraft(item.getDraftJson());
            LocalDateTime started = item.getStartedAt();
            LocalDateTime finished = item.getFinishedAt() != null ? item.getFinishedAt() : LocalDateTime.now();
            Long elapsed = started == null ? null : Math.max(0, Duration.between(started, finished).toMillis());
            itemViews.add(new AiGenerateTaskView.Item(
                    item.getId(), item.getSeq(), item.getStatus(),
                    draft == null ? item.getSubject() : draft.subject(),
                    draft == null ? item.getQuestionType() : draft.questionType(),
                    draft == null ? null : draft.stem(),
                    draft == null ? null : draft.options(),
                    draft == null ? null : draft.answer(),
                    draft == null ? null : draft.difficulty(),
                    item.getErrorMessage(), elapsed,
                    item.getErrorCode(), item.getSecurityEventId()));
        }

        String modelName = null;
        if (task.getModelId() != null) {
            LlmModel model = llmModelMapper.selectById(task.getModelId());
            modelName = model == null ? null : model.getName();
        }
        List<String> warnings = new ArrayList<>();
        if (task.getWarningsJson() != null) {
            try {
                warnings = objectMapper.readValue(task.getWarningsJson(), new TypeReference<List<String>>() {
                });
            } catch (Exception ignore) {
                warnings = List.of();
            }
        }
        return new AiGenerateTaskView(task.getId(), task.getSourceQuestionId(), task.getModelId(), modelName,
                task.getStatus(), task.getTotalItems(), task.getDoneItems(),
                task.getDemoMode() != null && task.getDemoMode() == 1, warnings, task.getErrorMsg(),
                task.getCreatedAt(), task.getUpdatedAt(), itemViews,
                securityTraceService.list(AiSecurityTraceService.SCENE_QUESTION_GEN,
                        AiSecurityTraceService.SUBJECT_AI_GENERATE_TASK, taskId));
    }

    /**
     * 当前教师最近一次「进行中」出题任务（用于关闭面板/刷新页面后恢复进度）。
     * 仅返回 PENDING/RUNNING，已完成任务按需由前端会话内保留，避免展示过期的旧结果。
     */
    public AiGenerateTaskView latest(Long sourceQuestionId) {
        Long teacherId = SecurityUtils.currentUserId();
        LambdaQueryWrapper<AiGenerateTask> wrapper = new LambdaQueryWrapper<AiGenerateTask>()
                .eq(AiGenerateTask::getTeacherId, teacherId)
                .in(AiGenerateTask::getStatus, "PENDING", "RUNNING")
                .orderByDesc(AiGenerateTask::getId)
                .last("LIMIT 1");
        if (sourceQuestionId != null) {
            wrapper.eq(AiGenerateTask::getSourceQuestionId, sourceQuestionId);
        }
        AiGenerateTask task = taskMapper.selectOne(wrapper);
        return task == null ? null : view(task.getId());
    }

    /** 单题重试：仅 FAILED 题可重试，成功后由 Runner 追加生成（不影响已完成题目） */
    @Transactional
    public void retryItem(Long itemId) {
        AiGenerateTaskItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "出题任务项不存在");
        }
        AiGenerateTask task = requireOwnedTask(item.getTaskId());
        if (!"FAILED".equals(item.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅失败的题目可重试");
        }
        itemMapper.update(null, new LambdaUpdateWrapper<AiGenerateTaskItem>()
                .eq(AiGenerateTaskItem::getId, itemId)
                .set(AiGenerateTaskItem::getStatus, "PENDING")
                .set(AiGenerateTaskItem::getErrorMessage, null)
                .set(AiGenerateTaskItem::getErrorCode, null)
                .set(AiGenerateTaskItem::getSecurityEventId, null)
                .set(AiGenerateTaskItem::getStartedAt, null)
                .set(AiGenerateTaskItem::getFinishedAt, null));
        // 重试时清理该题旧检查结论，重新按当前流程记录
        securityTraceService.resetItem(AiSecurityTraceService.SCENE_QUESTION_GEN,
                AiSecurityTraceService.SUBJECT_AI_GENERATE_TASK, task.getId(), item.getSeq());
        taskRunner.initItemNodes(task.getId(), item.getSeq());
        AiGenerateTask running = new AiGenerateTask();
        running.setId(task.getId());
        running.setStatus("RUNNING");
        running.setErrorMsg(null);
        taskMapper.updateById(running);

        Long taskId = task.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    taskRunner.executeTask(taskId);
                }
            });
        } else {
            taskRunner.executeTask(taskId);
        }
    }

    /** 模型适用性校验：存在、启用、场景 VARIANT 或 GENERAL（与出题能力一致） */
    private void validateModel(Long modelId) {
        if (modelId == null) {
            return;
        }
        LlmModel model = llmModelMapper.selectById(modelId);
        if (model == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型不存在");
        }
        if (model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "所选模型已停用");
        }
        if (!"VARIANT".equals(model.getScene()) && !"GENERAL".equals(model.getScene())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "所选模型不适用于出题场景");
        }
    }

    private AiGenerateTask requireOwnedTask(Long taskId) {
        AiGenerateTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "出题任务不存在");
        }
        if (!task.getTeacherId().equals(SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "该出题任务不属于当前账号");
        }
        return task;
    }

    private AiQuestionDraft parseDraft(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            AiDraftPayload payload = objectMapper.readValue(json, AiDraftPayload.class);
            return payload.draft();
        } catch (Exception e) {
            return null;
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
