package com.zhuxue.smartstudy.module.llmmodel.dto;

/**
 * 大模型连接测试结果（V2.11 M1）。
 * success=false 时 message 为真实失败原因（已脱敏），不伪装成功。
 */
public record LlmModelTestResponse(
        boolean success,
        int latencyMs,
        String message,
        String modelName
) {

    public static LlmModelTestResponse success(int latencyMs, String modelName) {
        return new LlmModelTestResponse(true, latencyMs, "连接成功，模型响应正常", modelName);
    }

    /** V2.11 M5：IMAGE 场景使用，明确说明本测试验证的是哪种能力 */
    public static LlmModelTestResponse success(int latencyMs, String modelName, String message) {
        return new LlmModelTestResponse(true, latencyMs, message, modelName);
    }

    public static LlmModelTestResponse failure(int latencyMs, String reason) {
        return new LlmModelTestResponse(false, latencyMs, reason, null);
    }
}
