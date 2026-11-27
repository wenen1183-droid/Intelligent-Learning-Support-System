package com.zhuxue.smartstudy.ai.provider.llm;

/**
 * LLM 调用响应。content 为模型原始输出（网关层再做输出过滤）。
 */
public record LlmResponse(String content, String modelName) {
}
