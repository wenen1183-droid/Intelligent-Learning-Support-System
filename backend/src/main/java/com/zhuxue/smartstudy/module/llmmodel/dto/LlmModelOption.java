package com.zhuxue.smartstudy.module.llmmodel.dto;

/**
 * 大模型选择器选项（V2.11 M1，供出题/学生助手等场景下拉使用）。
 * 不含任何密钥字段。
 */
public record LlmModelOption(
        Long id,
        String name,
        String modelId,
        String scene
) {
}
