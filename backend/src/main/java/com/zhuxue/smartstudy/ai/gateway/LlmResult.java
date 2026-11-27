package com.zhuxue.smartstudy.ai.gateway;

/**
 * LLM 调用结果（已过输出过滤，mock 时内容带 [DEMO-MODE] 标记）。
 */
public record LlmResult(String content, String modelName, int durationMs) {
}
