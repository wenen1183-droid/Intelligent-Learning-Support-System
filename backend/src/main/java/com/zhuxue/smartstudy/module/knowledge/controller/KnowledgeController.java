package com.zhuxue.smartstudy.module.knowledge.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeDetailResponse;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeNode;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeSaveRequest;
import com.zhuxue.smartstudy.module.knowledge.dto.PrerequisitesRequest;
import com.zhuxue.smartstudy.module.knowledge.service.KnowledgeService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 知识点接口（接口清单 2.3）。
 */
@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @GetMapping("/tree")
    public ApiResponse<List<KnowledgeNode>> tree(@RequestParam(required = false) String subject,
                                                 @RequestParam(required = false) String textbookVersion) {
        return ApiResponse.ok(knowledgeService.tree(subject, textbookVersion));
    }

    @GetMapping("/{id}")
    public ApiResponse<KnowledgeDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(knowledgeService.detail(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @WebOperation(type = "KNOWLEDGE_CREATE", module = "KNOWLEDGE", targetType = "KNOWLEDGE")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody KnowledgeSaveRequest request) {
        return ApiResponse.ok(Map.of("id", knowledgeService.create(request)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @WebOperation(type = "KNOWLEDGE_UPDATE", module = "KNOWLEDGE", targetType = "KNOWLEDGE", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody KnowledgeSaveRequest request) {
        knowledgeService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @WebOperation(type = "KNOWLEDGE_DELETE", module = "KNOWLEDGE", targetType = "KNOWLEDGE", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        knowledgeService.delete(id);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/prerequisites")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @WebOperation(type = "KNOWLEDGE_PREREQ_UPDATE", module = "KNOWLEDGE", targetType = "KNOWLEDGE", targetId = "#id")
    public ApiResponse<Void> updatePrerequisites(@PathVariable Long id,
                                                 @Valid @RequestBody PrerequisitesRequest request) {
        knowledgeService.updatePrerequisites(id, request);
        return ApiResponse.ok();
    }
}
