package com.zhuxue.smartstudy.module.question.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewRequest;
import com.zhuxue.smartstudy.module.question.dto.AiGeneratePreviewResponse;
import com.zhuxue.smartstudy.module.question.dto.AiGenerateSaveRequest;
import com.zhuxue.smartstudy.module.question.dto.AiGenerateTaskView;
import com.zhuxue.smartstudy.module.question.dto.QuestionDetailResponse;
import com.zhuxue.smartstudy.module.question.dto.QuestionListItem;
import com.zhuxue.smartstudy.module.question.dto.QuestionReviewRequest;
import com.zhuxue.smartstudy.module.question.dto.QuestionSaveRequest;
import com.zhuxue.smartstudy.module.question.dto.VariantGenerateRequest;
import com.zhuxue.smartstudy.module.question.dto.VariantGenerateResponse;
import com.zhuxue.smartstudy.module.question.service.AiGenerateTaskService;
import com.zhuxue.smartstudy.module.question.service.QuestionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 题库接口（接口清单 2.4），教师与管理员可用；私有题仅创建教师或管理员可访问。
 */
@RestController
@RequestMapping("/api/v1/questions")
@PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
@Validated
public class QuestionController {

    private final QuestionService questionService;
    private final AiGenerateTaskService aiGenerateTaskService;

    public QuestionController(QuestionService questionService,
                              AiGenerateTaskService aiGenerateTaskService) {
        this.questionService = questionService;
        this.aiGenerateTaskService = aiGenerateTaskService;
    }

    @GetMapping
    public ApiResponse<PageResult<QuestionListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Integer difficulty,
            @RequestParam(required = false) Long knowledgeId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String reviewStatus) {
        return ApiResponse.ok(questionService.page(page, size, subject, type, difficulty,
                knowledgeId, keyword, reviewStatus));
    }

    @PostMapping
    @WebOperation(type = "QUESTION_CREATE", module = "QUESTION", targetType = "QUESTION")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody QuestionSaveRequest request) {
        return ApiResponse.ok(Map.of("id", questionService.create(request)));
    }

    @GetMapping("/{id}")
    public ApiResponse<QuestionDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(questionService.detail(id));
    }

    @PutMapping("/{id}")
    @WebOperation(type = "QUESTION_UPDATE", module = "QUESTION", targetType = "QUESTION", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody QuestionSaveRequest request) {
        questionService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @WebOperation(type = "QUESTION_DELETE", module = "QUESTION", targetType = "QUESTION", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        questionService.delete(id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/variants")
    @WebOperation(type = "QUESTION_VARIANT_GENERATE", module = "QUESTION", targetType = "QUESTION", targetId = "#id")
    public ApiResponse<VariantGenerateResponse> generateVariants(@PathVariable Long id,
                                                                 @Valid @RequestBody VariantGenerateRequest request) {
        return ApiResponse.ok(questionService.createVariants(id, request));
    }

    /**
     * 可视化 AI 出题预览（V2.11 M4）：生成候选题目不入库，教师预览编辑勾选后再保存。
     */
    @PostMapping("/ai-generate/preview")
    @WebOperation(type = "AI_QUESTION_PREVIEW", module = "QUESTION", targetType = "QUESTION")
    public ApiResponse<AiGeneratePreviewResponse> previewAiQuestions(
            @Valid @RequestBody AiGeneratePreviewRequest request) {
        return ApiResponse.ok(questionService.previewVariants(request));
    }

    /**
     * 创建 AI 出题异步任务（V2.11）：立即返回 taskId，后端逐题真实调用模型，
     * 前端轮询任务进度即可看到真实的逐题状态（关闭面板/刷新页面不影响执行）。
     */
    @PostMapping("/ai-generate/tasks")
    @WebOperation(type = "AI_QUESTION_TASK_CREATE", module = "QUESTION", targetType = "QUESTION")
    public ApiResponse<Map<String, Long>> createAiGenerateTask(
            @Valid @RequestBody AiGeneratePreviewRequest request) {
        return ApiResponse.ok(Map.of("taskId", aiGenerateTaskService.create(request)));
    }

    /** 出题任务进度与结果（逐题状态来自后端真实执行） */
    @GetMapping("/ai-generate/tasks/{taskId}")
    public ApiResponse<AiGenerateTaskView> aiGenerateTask(@PathVariable Long taskId) {
        return ApiResponse.ok(aiGenerateTaskService.view(taskId));
    }

    /** 当前教师最近一次出题任务（关闭面板/刷新页面后恢复进度）；无任务时 data 为空 */
    @GetMapping("/ai-generate/tasks/latest")
    public ApiResponse<AiGenerateTaskView> latestAiGenerateTask(
            @RequestParam(required = false) Long sourceQuestionId) {
        return ApiResponse.ok(aiGenerateTaskService.latest(sourceQuestionId));
    }

    /** 失败题目单独重试（仅 FAILED 可重试，已完成题目不受影响） */
    @PostMapping("/ai-generate/tasks/items/{itemId}/retry")
    @WebOperation(type = "AI_QUESTION_TASK_RETRY", module = "QUESTION", targetType = "QUESTION", targetId = "#itemId")
    public ApiResponse<Void> retryAiGenerateItem(@PathVariable Long itemId) {
        aiGenerateTaskService.retryItem(itemId);
        return ApiResponse.ok();
    }

    /**
     * 保存勾选的 AI 生成题（V2.11 M4）：教师确认后以 APPROVED 入库。
     */
    @PostMapping("/ai-generate/save")
    @WebOperation(type = "AI_QUESTION_SAVE", module = "QUESTION", targetType = "QUESTION")
    public ApiResponse<Map<String, List<Long>>> saveAiQuestions(
            @Valid @RequestBody AiGenerateSaveRequest request) {
        return ApiResponse.ok(Map.of("ids", questionService.saveGenerated(request)));
    }

    @GetMapping("/{id}/variants")
    public ApiResponse<List<QuestionDetailResponse>> listVariants(@PathVariable Long id) {
        return ApiResponse.ok(questionService.listVariants(id));
    }

    @PostMapping("/{variantId}/review")
    @WebOperation(type = "QUESTION_REVIEW", module = "QUESTION", targetType = "QUESTION", targetId = "#variantId")
    public ApiResponse<Void> review(@PathVariable Long variantId,
                                    @Valid @RequestBody QuestionReviewRequest request) {
        questionService.review(variantId, request);
        return ApiResponse.ok();
    }
}
