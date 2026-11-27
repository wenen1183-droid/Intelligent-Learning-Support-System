package com.zhuxue.smartstudy.ai.provider.llm;

/**
 * LLM 对话消息。role 仅允许 system / user，禁止把用户输入拼进 system 消息。
 */
public record LlmMessage(String role, String content) {

    public LlmMessage {
        if (role == null || content == null) {
            throw new IllegalArgumentException("role/content 不能为空");
        }
        if (!role.equals("system") && !role.equals("user") && !role.equals("assistant")) {
            throw new IllegalArgumentException("非法 role: " + role);
        }
    }

    public static LlmMessage system(String content) {
        return new LlmMessage("system", content);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage("user", content);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage("assistant", content);
    }
}
