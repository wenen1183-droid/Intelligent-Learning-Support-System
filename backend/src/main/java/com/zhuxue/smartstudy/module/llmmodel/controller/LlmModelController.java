package com.zhuxue.smartstudy.module.llmmodel.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelOption;
import com.zhuxue.smartstudy.module.llmmodel.service.LlmModelService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 大模型选择器选项接口（V2.11 M1）。
 * 登录用户可访问（供 AI 出题 / 学生助手选择模型），只返回启用中的模型，
 * 不含任何密钥字段。
 */
@RestController
@RequestMapping("/api/v1/llm-models")
public class LlmModelController {

    private final LlmModelService llmModelService;

    public LlmModelController(LlmModelService llmModelService) {
        this.llmModelService = llmModelService;
    }

    @GetMapping("/options")
    public ApiResponse<List<LlmModelOption>> options(@RequestParam(required = false) String scene) {
        return ApiResponse.ok(llmModelService.options(scene));
    }
}
