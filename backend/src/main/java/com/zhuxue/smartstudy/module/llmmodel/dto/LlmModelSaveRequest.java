package com.zhuxue.smartstudy.module.llmmodel.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新增/编辑大模型配置（V2.11 M1）。
 * 编辑时 apiKey 留空表示保留原值；新增时 apiKey 必填（服务层校验）。
 */
public record LlmModelSaveRequest(

        @NotBlank(message = "模型名称不能为空")
        @Size(max = 64, message = "模型名称长度不能超过 64")
        String name,

        @NotBlank(message = "供应商标识不能为空")
        @Size(max = 32, message = "供应商标识长度不能超过 32")
        String provider,

        @NotBlank(message = "接口地址不能为空")
        @Size(max = 255, message = "接口地址长度不能超过 255")
        String baseUrl,

        @Size(max = 512, message = "API Key 长度不能超过 512")
        String apiKey,

        @NotBlank(message = "模型标识不能为空")
        @Size(max = 128, message = "模型标识长度不能超过 128")
        String modelId,

        @NotBlank(message = "适用场景不能为空")
        @Size(max = 32, message = "适用场景长度不能超过 32")
        String scene,

        @Size(max = 255, message = "备注长度不能超过 255")
        String remark
) {
}
