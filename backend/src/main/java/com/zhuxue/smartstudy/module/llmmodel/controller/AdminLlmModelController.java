package com.zhuxue.smartstudy.module.llmmodel.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelEnabledRequest;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelSaveRequest;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelTestResponse;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelView;
import com.zhuxue.smartstudy.module.llmmodel.service.LlmModelService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 大模型配置管理接口（V2.11 M1），仅管理员。
 * api_key 任何情况下不以明文返回；连接测试由后端真实发起请求。
 */
@RestController
@RequestMapping("/api/v1/admin/llm-models")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLlmModelController {

    private final LlmModelService llmModelService;

    public AdminLlmModelController(LlmModelService llmModelService) {
        this.llmModelService = llmModelService;
    }

    @GetMapping
    public ApiResponse<List<LlmModelView>> list() {
        return ApiResponse.ok(llmModelService.list());
    }

    @PostMapping
    @WebOperation(type = "LLM_MODEL_CREATE", module = "LLM_MODEL", targetType = "LLM_MODEL")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody LlmModelSaveRequest request) {
        return ApiResponse.ok(Map.of("id", llmModelService.create(request)));
    }

    @PutMapping("/{id}")
    @WebOperation(type = "LLM_MODEL_UPDATE", module = "LLM_MODEL", targetType = "LLM_MODEL", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody LlmModelSaveRequest request) {
        llmModelService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @WebOperation(type = "LLM_MODEL_DELETE", module = "LLM_MODEL", targetType = "LLM_MODEL", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        llmModelService.delete(id);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/enabled")
    @WebOperation(type = "LLM_MODEL_ENABLED", module = "LLM_MODEL", targetType = "LLM_MODEL", targetId = "#id")
    public ApiResponse<Void> setEnabled(@PathVariable Long id,
                                        @Valid @RequestBody LlmModelEnabledRequest request) {
        llmModelService.setEnabled(id, request.enabled());
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/default")
    @WebOperation(type = "LLM_MODEL_DEFAULT", module = "LLM_MODEL", targetType = "LLM_MODEL", targetId = "#id")
    public ApiResponse<Void> setDefault(@PathVariable Long id) {
        llmModelService.setDefault(id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/test")
    @WebOperation(type = "LLM_MODEL_TEST", module = "LLM_MODEL", targetType = "LLM_MODEL", targetId = "#id")
    public ApiResponse<LlmModelTestResponse> test(@PathVariable Long id) {
        return ApiResponse.ok(llmModelService.test(id));
    }
}
