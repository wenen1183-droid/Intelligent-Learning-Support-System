package com.zhuxue.smartstudy.ai.gateway;

/**
 * AI 调用场景，与 llm_model.scene 取值一致（V2.11 M1）。
 * GENERAL 表示通用模型：可作为任意场景的显式选择项或全局默认。
 */
public enum AiScene {

    CHAT("CHAT"),
    GRADE("GRADE"),
    VARIANT("VARIANT"),
    SCRIPT("SCRIPT"),
    VIDEO("VIDEO"),
    /** V2.11 M5：知识图解图像生成（与文本对话协议不同，需真实图像生成接口适配） */
    IMAGE("IMAGE"),
    GENERAL("GENERAL");

    private final String code;

    AiScene(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /** 合法场景值校验（llm_model.scene 写入前使用） */
    public static boolean isValid(String value) {
        if (value == null) {
            return false;
        }
        for (AiScene scene : values()) {
            if (scene.code.equals(value)) {
                return true;
            }
        }
        return false;
    }
}
