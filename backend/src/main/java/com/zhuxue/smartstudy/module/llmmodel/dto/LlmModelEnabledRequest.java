package com.zhuxue.smartstudy.module.llmmodel.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 启用/停用大模型配置（V2.11 M1）。
 */
public record LlmModelEnabledRequest(

        @NotNull(message = "enabled 不能为空")
        Boolean enabled
) {
}
