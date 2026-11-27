package com.zhuxue.smartstudy.ai.gateway;

/**
 * AI 调用类型，与 ai_audit_log.call_type 取值一致。
 */
public enum AiCallType {

    LLM_CHAT("LLM_CHAT"),
    LLM_GRADE("LLM_GRADE"),
    LLM_VARIANT("LLM_VARIANT"),
    LLM_SCRIPT("LLM_SCRIPT"),
    VIDEO_SUBMIT("VIDEO_SUBMIT"),
    VIDEO_QUERY("VIDEO_QUERY"),
    /** 连接测试（V2.11 M1，管理员在大模型配置页发起） */
    LLM_TEST("LLM_TEST"),
    /** 知识图解内容方案生成（V2.11 M5 第二步，文本类模型） */
    LLM_KG_PLAN("LLM_KG_PLAN"),
    /** 知识图解图片生成（V2.11 M5 第二步，IMAGE 场景真实图像接口） */
    IMAGE_GENERATE("IMAGE_GENERATE");

    private final String code;

    AiCallType(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
