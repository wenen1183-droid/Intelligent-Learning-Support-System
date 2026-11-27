package com.zhuxue.smartstudy.ai.provider.llm;

/**
 * 大模型供应商适配接口。实现：MockLlmProvider（离线演示）/ 真实供应商（后续接入）。
 */
public interface LlmProvider {

    /** 供应商标识，写入 ai_audit_log.provider */
    String getName();

    LlmResponse chat(LlmRequest request);
}
