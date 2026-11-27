package com.zhuxue.smartstudy.ai.provider.llm;

import java.util.List;

/**
 * LLM 调用请求。timeoutSeconds 由 Provider 负责落实（默认 app.ai.timeout-seconds=90，
 * 豆包推理模型批改/变式耗时较长，2026-11-05 由 25 秒调整而来）。
 */
public record LlmRequest(List<LlmMessage> messages,
                         String model,
                         double temperature,
                         int maxTokens,
                         int timeoutSeconds) {
}
