package com.zhuxue.smartstudy.ai.gateway;

import com.zhuxue.smartstudy.ai.guard.AiInputGuard;
import com.zhuxue.smartstudy.ai.guard.AiOutputFilter;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.ai.prompt.PromptTemplateService;
import com.zhuxue.smartstudy.ai.provider.llm.LlmMessage;
import com.zhuxue.smartstudy.ai.provider.llm.LlmProvider;
import com.zhuxue.smartstudy.ai.provider.llm.LlmRequest;
import com.zhuxue.smartstudy.ai.provider.llm.LlmResponse;
import com.zhuxue.smartstudy.ai.provider.llm.OpenAiCompatibleClient;
import com.zhuxue.smartstudy.audit.service.AiAuditService;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.infra.config.AppProperties;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * AI 能力网关实现（规格 6.5 / 6.6）。
 * 业务代码禁止绕过本网关直接访问 Provider。
 * <p>
 * V2.11 M1 统一大模型调用管理：
 * invokeLlm 先经 {@link LlmModelRouter} 解析模型（显式 modelId → 场景默认 → 全局默认）；
 * 命中配置模型则走 {@link OpenAiCompatibleClient} 真实 HTTP 调用（支持 app.ai.max-retries 重试），
 * 未命中则回退原有 LlmProvider Bean（Mock），行为与 V2.11 之前完全一致。
 */
@Service
public class AiGatewayImpl implements AiGateway {

    private static final Logger log = LoggerFactory.getLogger(AiGatewayImpl.class);

    private final LlmProvider llmProvider;
    private final PromptTemplateService promptService;
    private final AiInputGuard inputGuard;
    private final AiOutputFilter outputFilter;
    private final AiAuditService auditService;
    private final AppProperties properties;
    private final LlmModelRouter llmModelRouter;
    private final OpenAiCompatibleClient openAiCompatibleClient;
    private final SecurityEventService securityEventService;

    public AiGatewayImpl(LlmProvider llmProvider,
                         PromptTemplateService promptService,
                         AiInputGuard inputGuard,
                         AiOutputFilter outputFilter,
                         AiAuditService auditService,
                         AppProperties properties,
                         LlmModelRouter llmModelRouter,
                         OpenAiCompatibleClient openAiCompatibleClient,
                         SecurityEventService securityEventService) {
        this.llmProvider = llmProvider;
        this.promptService = promptService;
        this.inputGuard = inputGuard;
        this.outputFilter = outputFilter;
        this.auditService = auditService;
        this.properties = properties;
        this.llmModelRouter = llmModelRouter;
        this.openAiCompatibleClient = openAiCompatibleClient;
        this.securityEventService = securityEventService;
    }

    @Override
    public LlmResult chat(Long sessionId, String userMessage, List<LlmMessage> history, Long modelId) {
        guardOrAudit(AiCallType.LLM_CHAT, sessionId, llmProvider.getName(), () -> {
            inputGuard.checkChat(userMessage);
            if (history != null) {
                for (LlmMessage message : history) {
                    if ("user".equals(message.role()) && message.content() != null) {
                        inputGuard.checkChat(message.content());
                    }
                }
            }
        }, userMessage);
        String systemPrompt = promptService.load("chat.system");
        String userPrompt = promptService.render("chat.user", Map.of("message", userMessage));
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(systemPrompt));
        if (history != null) {
            messages.addAll(history);
        }
        messages.add(LlmMessage.user(userPrompt));
        return invokeLlm(AiCallType.LLM_CHAT, sessionId, userPrompt, messages, AiScene.CHAT, modelId);
    }

    @Override
    public LlmResult gradeQuestion(String stem, String questionType, String standardAnswer, String studentAnswer, String maxScore, Long modelId) {
        guardOrAudit(AiCallType.LLM_GRADE, null, llmProvider.getName(), () -> {
            inputGuard.checkAnalysis("题干", stem);
            inputGuard.checkAnalysis("参考答案", standardAnswer);
            // 学生作答按「数据」处理：夹带评分/越权指令时在调用模型前拦截
            inputGuard.checkGradingAnswer(studentAnswer);
        }, studentAnswer);
        // 字段白名单：只发送评分所需的题干、题型、参考答案、作答与满分，不携带姓名/学号等身份字段
        String systemPrompt = promptService.load("grade.system");
        String userPrompt = promptService.render("grade.user", Map.of(
                "questionType", gradeTypeLabel(questionType),
                "stem", stem,
                "answer", standardAnswer,
                "studentAnswer", studentAnswer,
                "maxScore", maxScore == null ? "" : maxScore));
        return invokeLlm(AiCallType.LLM_GRADE, null, userPrompt,
                List.of(LlmMessage.system(systemPrompt), LlmMessage.user(userPrompt)), AiScene.GRADE, modelId);
    }

    /** 题型编码转中文标签（批改提示词展示用），未知或空返回通用主观题 */
    private String gradeTypeLabel(String questionType) {
        if (questionType == null) {
            return "主观题";
        }
        return switch (questionType) {
            case "FILL_BLANK" -> "填空题";
            case "SHORT_ANSWER" -> "简答题";
            default -> "主观题（" + questionType + "）";
        };
    }

    @Override
    public LlmResult generateVariant(String stem, String optionsJson, String answer, String knowledgeName, Long modelId) {
        guardOrAudit(AiCallType.LLM_VARIANT, null, llmProvider.getName(), () -> {
            inputGuard.checkAnalysis("题干", stem);
            // 选项、参考答案、知识点同样作为外发字段检查（此前只检查题干）
            if (optionsJson != null && !optionsJson.isBlank()) {
                inputGuard.checkAnalysis("选项", optionsJson);
            }
            if (answer != null && !answer.isBlank()) {
                inputGuard.checkAnalysis("参考答案", answer);
            }
            if (knowledgeName != null && !knowledgeName.isBlank()) {
                inputGuard.checkAnalysis("知识点", knowledgeName);
            }
        }, stem);
        String systemPrompt = promptService.load("variant.system");
        String userPrompt = promptService.render("variant.user", Map.of(
                "stem", stem,
                "options", optionsJson == null ? "" : optionsJson,
                "answer", answer == null ? "" : answer,
                "knowledgeName", knowledgeName == null ? "" : knowledgeName));
        return invokeLlm(AiCallType.LLM_VARIANT, null, userPrompt,
                List.of(LlmMessage.system(systemPrompt), LlmMessage.user(userPrompt)), AiScene.VARIANT, modelId);
    }

    @Override
    public LlmResult generateKnowledgeGraphPlan(String title, String knowledgeNames, String wrongSummary, Integer imageCount, Long modelId) {
        // 输入均为教学材料（教师可见）：标题、知识点、班级汇总摘要全部检查后进入模板渲染
        guardOrAudit(AiCallType.LLM_KG_PLAN, null, llmProvider.getName(), () -> {
            inputGuard.checkKgPlanField("图解标题", title);
            if (knowledgeNames != null && !knowledgeNames.isBlank()) {
                inputGuard.checkKgPlanField("知识点", knowledgeNames);
            }
            if (wrongSummary != null && !wrongSummary.isBlank()) {
                inputGuard.checkKgPlanField("班级学情摘要", wrongSummary);
            }
        }, title);
        String systemPrompt = promptService.load("kgplan.system");
        String userPrompt = promptService.render("kgplan.user", Map.of(
                "title", title == null ? "" : title,
                "knowledgeNames", knowledgeNames == null ? "" : knowledgeNames,
                "wrongSummary", wrongSummary == null ? "" : wrongSummary,
                "imageCount", imageCount == null ? "6" : String.valueOf(imageCount)));
        return invokeLlm(AiCallType.LLM_KG_PLAN, null, userPrompt,
                List.of(LlmMessage.system(systemPrompt), LlmMessage.user(userPrompt)), AiScene.GENERAL, modelId);
    }

    // ---------- 内部：统一调用链 ----------

    /** 第二层输入校验；被拦截时以 BLOCKED 写审计后原样抛出（带安全事件编号） */
    private void guardOrAudit(AiCallType callType, Long sessionId, String provider, Runnable check, String rawInput) {
        try {
            check.run();
        } catch (BusinessException e) {
            auditService.record(callType, sessionId, provider, null, rawInput, null,
                    "BLOCKED", String.valueOf(e.getErrorCode().getCode()), 0);
            // 前置检查未通过：模型调用节点标记为「未执行」
            AiSecurityTrace.skipped("AI_CALL", "模型调用");
            throw e;
        }
    }

    /**
     * V2.11 M1：先路由后调用。
     * 命中 llm_model 配置 → 真实 HTTP 调用（重试 max-retries 次，4xx 不重试）；
     * 未命中 → 原有 LlmProvider Bean（Mock 回退，行为不变）。
     */
    private LlmResult invokeLlm(AiCallType callType, Long sessionId, String auditInput,
                                List<LlmMessage> messages, AiScene scene, Long modelId) {
        LlmModel model = llmModelRouter.resolve(scene, modelId);
        if (model != null) {
            return invokeConfiguredLlm(callType, sessionId, auditInput, messages, model);
        }
        long start = System.currentTimeMillis();
        try {
            LlmRequest request = new LlmRequest(messages,
                    properties.getAi().getLlm().getModel(),
                    0.3,
                    2000,
                    properties.getAi().getTimeoutSeconds());
            LlmResponse response = llmProvider.chat(request);
            int durationMs = (int) (System.currentTimeMillis() - start);
            traceOutputFilter(callType, response.content());
            String output = outputFilter.filter(response.content());
            AiSecurityTrace.pass("AI_CALL", "模型调用", "模型已返回（耗时 " + durationMs + "ms）");
            auditService.record(callType, sessionId, llmProvider.getName(), response.modelName(),
                    auditInput, output, "SUCCESS", null, durationMs);
            return new LlmResult(output, response.modelName(), durationMs);
        } catch (Exception e) {
            throw auditAndWrap(callType, llmProvider.getName(), auditInput, start, e);
        }
    }

    /** 配置模型（llm_model）真实调用路径 */
    private LlmResult invokeConfiguredLlm(AiCallType callType, Long sessionId, String auditInput,
                                          List<LlmMessage> messages, LlmModel model) {
        long start = System.currentTimeMillis();
        try {
            LlmResponse response = invokeRealWithRetry(model, messages);
            int durationMs = (int) (System.currentTimeMillis() - start);
            // 真实模型输出不做 [DEMO-MODE] 标记，但脱敏与 XSS 过滤照常执行
            traceOutputFilter(callType, response.content());
            String output = outputFilter.filter(response.content(), false);
            AiSecurityTrace.pass("AI_CALL", "模型调用", "模型已返回（耗时 " + durationMs + "ms）");
            auditService.record(callType, sessionId, model.getProvider(), response.modelName(),
                    auditInput, output, "SUCCESS", null, durationMs);
            return new LlmResult(output, response.modelName(), durationMs);
        } catch (Exception e) {
            throw auditAndWrap(callType, model.getProvider(), auditInput, start, e);
        }
    }

    /** 真实调用 + 重试（app.ai.max-retries：失败后重试次数；仅超时/IO/5xx 重试，4xx 立即失败） */
    private LlmResponse invokeRealWithRetry(LlmModel model, List<LlmMessage> messages) {
        int maxAttempts = 1 + Math.max(0, properties.getAi().getMaxRetries());
        OpenAiCompatibleClient.CallFailure last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return openAiCompatibleClient.chat(model.getBaseUrl(), model.getApiKey(),
                        model.getModelId(), messages, 0.3, 2000,
                        properties.getAi().getTimeoutSeconds());
            } catch (OpenAiCompatibleClient.CallFailure e) {
                last = e;
                if (!e.isRetryable() || attempt == maxAttempts) {
                    throw e;
                }
                log.warn("AI 真实调用失败将重试 model={} attempt={}/{} err={}",
                        model.getModelId(), attempt, maxAttempts, e.getMessage());
            }
        }
        throw last;
    }

    /** 失败路径：审计 TIMEOUT/FAILED 后抛出对外错误码（不暴露堆栈） */
    private BusinessException auditAndWrap(AiCallType callType, String provider, String auditInput, long start, Exception e) {
        int durationMs = (int) (System.currentTimeMillis() - start);
        boolean timeout = isTimeout(e);
        ErrorCode errorCode = timeout ? ErrorCode.AI_TIMEOUT : ErrorCode.AI_UNAVAILABLE;
        auditService.record(callType, null, provider, null, auditInput, null,
                timeout ? "TIMEOUT" : "FAILED", String.valueOf(errorCode.getCode()), durationMs);
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL, "AI_CALL_FAILED",
                timeout ? "AI_CALL_TIMEOUT" : "AI_CALL_ERROR", "MEDIUM", "MANUAL", "FAILED",
                null, null,
                "AI 调用失败（" + callType.getCode() + "，耗时 " + durationMs + "ms）："
                        + (timeout ? "请求超时" : "服务不可用，已保留待处理"));
        AiSecurityTrace.failed("AI_CALL", "模型调用",
                timeout ? "AI_CALL_TIMEOUT" : "AI_CALL_ERROR",
                timeout ? "模型调用超时，未返回结果" : "模型调用失败，已保留待处理", eventId);
        log.warn("AI 调用失败 type={} timeout={} err={}", callType.getCode(), timeout, e.getMessage());
        return new BusinessException(errorCode).withEventId(eventId);
    }

    /**
     * 输出风险检测：模型输出含脚本/HTML 标签时由 {@link AiOutputFilter} 消毒，
     * 此处记录一次真实处置事件与检查节点（不记录原文）。
     */
    private void traceOutputFilter(AiCallType callType, String rawOutput) {
        if (rawOutput != null) {
            String lower = rawOutput.toLowerCase();
            if (lower.contains("<script") || lower.contains("<iframe") || lower.contains("javascript:")) {
                Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL, "AI_OUTPUT_SANITIZED",
                        "AI_OUTPUT_HTML_FILTERED", "MEDIUM", "MASK", "PASS", null, null,
                        "AI 输出含可疑脚本/HTML，已过滤后返回（" + callType.getCode() + "）");
                AiSecurityTrace.record("OUTPUT_FILTER", "输出内容过滤",
                        AiSecurityTrace.Status.MASKED, "AI_OUTPUT_HTML_FILTERED",
                        "AI 输出含可疑脚本/HTML，已过滤后返回", eventId);
                return;
            }
        }
        AiSecurityTrace.pass("OUTPUT_FILTER", "输出内容过滤", "未发现脚本/HTML 风险");
    }

    private boolean isTimeout(Throwable e) {
        if (e instanceof OpenAiCompatibleClient.CallFailure failure) {
            return failure.isTimeout();
        }
        Throwable current = e;
        while (current != null) {
            if (current instanceof TimeoutException || current instanceof SocketTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
