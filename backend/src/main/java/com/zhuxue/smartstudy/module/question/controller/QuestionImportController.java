package com.zhuxue.smartstudy.module.question.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.question.dto.ImportConfirmRequest;
import com.zhuxue.smartstudy.module.question.dto.ImportConfirmResponse;
import com.zhuxue.smartstudy.module.question.dto.ImportItemDto;
import com.zhuxue.smartstudy.module.question.dto.ImportItemUpdateRequest;
import com.zhuxue.smartstudy.module.question.dto.ImportTaskResponse;
import com.zhuxue.smartstudy.module.question.service.QuestionImportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * docx 题库导入接口（接口清单 2.4），仅教师可用且只能访问本人上传的任务。
 */
@RestController
@RequestMapping("/api/v1/questions")
@PreAuthorize("hasRole('TEACHER')")
@Validated
public class QuestionImportController {

    private final QuestionImportService importService;

    public QuestionImportController(QuestionImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/import")
    @WebOperation(type = "QUESTION_IMPORT", module = "QUESTION")
    public ResponseEntity<ApiResponse<ImportTaskResponse>> upload(@RequestPart("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(importService.upload(file)));
    }

    @GetMapping("/import-tasks/{taskId}")
    public ApiResponse<ImportTaskResponse> status(@PathVariable Long taskId) {
        return ApiResponse.ok(importService.status(taskId));
    }

    @GetMapping("/import-tasks/{taskId}/preview")
    public ApiResponse<PageResult<ImportItemDto>> preview(
            @PathVariable Long taskId,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(importService.preview(taskId, page, size));
    }

    @PutMapping("/import-tasks/{taskId}/items/{itemNo}")
    @WebOperation(type = "QUESTION_IMPORT_ITEM_UPDATE", module = "QUESTION", targetType = "QUESTION_IMPORT_TASK",
            targetId = "#taskId")
    public ApiResponse<Void> updateItem(@PathVariable Long taskId,
                                        @PathVariable int itemNo,
                                        @Valid @RequestBody ImportItemUpdateRequest request) {
        importService.updateItem(taskId, itemNo, request);
        return ApiResponse.ok();
    }

    @PostMapping("/import-tasks/{taskId}/confirm")
    @WebOperation(type = "QUESTION_IMPORT_CONFIRM", module = "QUESTION", targetType = "QUESTION_IMPORT_TASK",
            targetId = "#taskId")
    public ApiResponse<ImportConfirmResponse> confirm(@PathVariable Long taskId,
                                                      @Valid @RequestBody ImportConfirmRequest request) {
        return ApiResponse.ok(importService.confirm(taskId, request));
    }
}
