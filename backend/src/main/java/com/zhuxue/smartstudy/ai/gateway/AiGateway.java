package com.zhuxue.smartstudy.ai.gateway;

import com.zhuxue.smartstudy.ai.provider.llm.LlmMessage;

import java.util.List;

/**
 * AI 能力网关：业务模块对 AI 的唯一入口。
 * 调用链固定为：第二层输入校验 → Prompt 模板渲染(System/User 隔离) → Provider 调用
 * → 输出过滤 → 审计落库（哈希链），任何一步失败都会留下审计记录。
 * <p>
 * V2.11 M1：大模型统一路由。带 modelId 的重载允许调用方显式选择模型；
 * modelId 为 null 时按「场景默认 → 全局默认 → Mock 回退」解析（见 LlmModelRouter）。
 * 旧签名保留为 default 方法，既有调用点无需改动。
 */
public interface AiGateway {

    /** 答疑对话（启发式引导，禁止直接给完整答案） */
    default LlmResult chat(Long sessionId, String userMessage, List<LlmMessage> history) {
        return chat(sessionId, userMessage, history, null);
    }

    /** @param modelId 显式选择的 llm_model.id，null 走默认路由 */
    LlmResult chat(Long sessionId, String userMessage, List<LlmMessage> history, Long modelId);

    /** 批改评分，返回 JSON：score/maxScore/analysis/errorTags/confidence */
    default LlmResult gradeQuestion(String stem, String standardAnswer, String studentAnswer, String maxScore) {
        return gradeQuestion(stem, null, standardAnswer, studentAnswer, maxScore, null);
    }

    /** @param modelId 显式选择的 llm_model.id，null 走默认路由 */
    default LlmResult gradeQuestion(String stem, String standardAnswer, String studentAnswer, String maxScore, Long modelId) {
        return gradeQuestion(stem, null, standardAnswer, studentAnswer, maxScore, modelId);
    }

    /**
     * 批改评分（V2.11 批改修复增强：传入题型，供提示词按题型区分评分规则）。
     * @param questionType 题目类型编码（FILL_BLANK/SHORT_ANSWER 等），null 视为通用主观题
     * @param modelId 显式选择的 llm_model.id，null 走默认路由
     */
    LlmResult gradeQuestion(String stem, String questionType, String standardAnswer, String studentAnswer, String maxScore, Long modelId);

    /** 基于原题生成变式题，返回 JSON：stem/options/answer/difficulty */
    default LlmResult generateVariant(String stem, String optionsJson, String answer, String knowledgeName) {
        return generateVariant(stem, optionsJson, answer, knowledgeName, null);
    }

    /** @param modelId 显式选择的 llm_model.id，null 走默认路由 */
    LlmResult generateVariant(String stem, String optionsJson, String answer, String knowledgeName, Long modelId);

    /** 生成知识图解内容方案（V2.11 M5），返回 JSON：title/overview/pages[]（seq/title/explain/imagePrompt） */
    default LlmResult generateKnowledgeGraphPlan(String title, String knowledgeNames, String wrongSummary, Integer imageCount) {
        return generateKnowledgeGraphPlan(title, knowledgeNames, wrongSummary, imageCount, null);
    }

    /** @param modelId 显式选择的 llm_model.id，null 走默认路由 */
    LlmResult generateKnowledgeGraphPlan(String title, String knowledgeNames, String wrongSummary, Integer imageCount, Long modelId);
}
