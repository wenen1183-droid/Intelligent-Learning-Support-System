package com.zhuxue.smartstudy.module.assignment.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentDetailResponse;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentListItem;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentSaveRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionCreateRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionCreateResponse;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionListItem;
import com.zhuxue.smartstudy.module.assignment.service.AssignmentService;
import com.zhuxue.smartstudy.module.assignment.service.SubmissionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * 作业接口（接口清单 2.6 /assignments）。
 */
@RestController
@RequestMapping("/api/v1/assignments")
@Validated
public class AssignmentController {

    private final AssignmentService assignmentService;
    private final SubmissionService submissionService;

    public AssignmentController(AssignmentService assignmentService, SubmissionService submissionService) {
        this.assignmentService = assignmentService;
        this.submissionService = submissionService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<PageResult<AssignmentListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(assignmentService.page(page, size, classId, status));
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "ASSIGNMENT_CREATE", module = "ASSIGNMENT", targetType = "ASSIGNMENT")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody AssignmentSaveRequest request) {
        return ApiResponse.ok(Map.of("id", assignmentService.create(request)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<AssignmentDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(assignmentService.detail(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "ASSIGNMENT_UPDATE", module = "ASSIGNMENT", targetType = "ASSIGNMENT", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody AssignmentSaveRequest request) {
        assignmentService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "ASSIGNMENT_DELETE", module = "ASSIGNMENT", targetType = "ASSIGNMENT", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        assignmentService.delete(id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "ASSIGNMENT_PUBLISH", module = "ASSIGNMENT", targetType = "ASSIGNMENT", targetId = "#id")
    public ApiResponse<Void> publish(@PathVariable Long id) {
        assignmentService.publish(id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/submissions")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<PageResult<SubmissionListItem>> submissions(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(assignmentService.submissions(id, page, size, status));
    }

    @PostMapping("/{id}/submissions")
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "SUBMISSION_CREATE", module = "ASSIGNMENT", targetType = "ASSIGNMENT", targetId = "#id")
    public ResponseEntity<ApiResponse<SubmissionCreateResponse>> createSubmission(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) SubmissionCreateRequest request) {
        SubmissionCreateResponse response = submissionService.create(id, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response));
    }
}
