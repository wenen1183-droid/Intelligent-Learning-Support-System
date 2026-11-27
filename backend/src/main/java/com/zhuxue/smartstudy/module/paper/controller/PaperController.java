package com.zhuxue.smartstudy.module.paper.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.paper.dto.PaperDetailResponse;
import com.zhuxue.smartstudy.module.paper.dto.PaperListItem;
import com.zhuxue.smartstudy.module.paper.dto.PaperPreviewResponse;
import com.zhuxue.smartstudy.module.paper.dto.PaperQuestionsUpdateRequest;
import com.zhuxue.smartstudy.module.paper.dto.PaperSaveRequest;
import com.zhuxue.smartstudy.module.paper.service.PaperService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 试卷组卷接口（接口清单 2.5），仅教师可用。
 */
@RestController
@RequestMapping("/api/v1/papers")
@PreAuthorize("hasRole('TEACHER')")
@Validated
public class PaperController {

    private final PaperService paperService;

    public PaperController(PaperService paperService) {
        this.paperService = paperService;
    }

    @GetMapping
    public ApiResponse<PageResult<PaperListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(paperService.page(page, size, subject, status, keyword));
    }

    @PostMapping
    @WebOperation(type = "PAPER_CREATE", module = "PAPER", targetType = "PAPER")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody PaperSaveRequest request) {
        return ApiResponse.ok(Map.of("id", paperService.create(request)));
    }

    @GetMapping("/{id}")
    public ApiResponse<PaperDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(paperService.detail(id));
    }

    @PutMapping("/{id}")
    @WebOperation(type = "PAPER_UPDATE", module = "PAPER", targetType = "PAPER", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody PaperSaveRequest request) {
        paperService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @WebOperation(type = "PAPER_DELETE", module = "PAPER", targetType = "PAPER", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        paperService.delete(id);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/questions")
    @WebOperation(type = "PAPER_QUESTIONS_UPDATE", module = "PAPER", targetType = "PAPER", targetId = "#id")
    public ApiResponse<Void> setQuestions(@PathVariable Long id,
                                         @Valid @RequestBody PaperQuestionsUpdateRequest request) {
        paperService.setQuestions(id, request);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/preview")
    public ApiResponse<PaperPreviewResponse> preview(@PathVariable Long id) {
        return ApiResponse.ok(paperService.preview(id));
    }
}
