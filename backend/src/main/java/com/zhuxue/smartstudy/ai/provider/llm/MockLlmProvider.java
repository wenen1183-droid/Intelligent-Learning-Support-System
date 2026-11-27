package com.zhuxue.smartstudy.ai.provider.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Mock LLM Provider：不发起任何网络调用，返回固定的演示内容。
 * 输出统一由 AiOutputFilter 追加 [DEMO-MODE] 标记（概要设计：mock 内容必须可识别）。
 */
@Component
@ConditionalOnProperty(name = "app.ai.mode", havingValue = "mock", matchIfMissing = true)
public class MockLlmProvider implements LlmProvider {

    public static final String MODEL_NAME = "mock-llm-v1";

    @Override
    public String getName() {
        return "mock";
    }

    @Override
    public LlmResponse chat(LlmRequest request) {
        String systemPrompt = request.messages().stream()
                .filter(m -> "system".equals(m.role()))
                .map(LlmMessage::content)
                .findFirst()
                .orElse("");
        return new LlmResponse(cannedReply(systemPrompt), MODEL_NAME);
    }

    /**
     * 按场景（由 system prompt 判定）返回格式正确的演示内容，保证下游解析链路可验证。
     */
    private String cannedReply(String systemPrompt) {
        if (systemPrompt.contains("批改")) {
            return "{\"score\": 0, \"maxScore\": 0, \"analysis\": \"模拟批改结果：请接入真实模型后使用。\","
                    + " \"errorTags\": [], \"confidence\": 0}";
        }
        if (systemPrompt.contains("变式")) {
            return "{\"stem\": \"模拟变式题题干（接入真实模型后生成）\", \"options\": [],"
                    + " \"answer\": \"模拟答案\", \"difficulty\": 3}";
        }
        // 答疑场景：纯文本启发式引导
        return "这是一个很好的问题！我们先一起回顾一下相关的基本概念，"
                + "你可以先说说自己对哪一步不太理解吗？（当前为模拟回复，接入真实模型后将提供启发式引导）";
    }
}
