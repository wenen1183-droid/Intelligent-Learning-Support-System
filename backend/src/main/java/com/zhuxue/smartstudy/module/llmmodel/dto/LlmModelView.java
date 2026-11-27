package com.zhuxue.smartstudy.module.llmmodel.dto;

import java.time.LocalDateTime;

/**
 * 大模型配置列表视图（V2.11 M1）。apiKeyMasked 为脱敏值，明文密钥任何情况下不返回前端。
 */
public record LlmModelView(
        Long id,
        String name,
        String provider,
        String baseUrl,
        String apiKeyMasked,
        String modelId,
        String scene,
        Integer enabled,
        Integer isDefault,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
