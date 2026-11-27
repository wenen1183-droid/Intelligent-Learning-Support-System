package com.zhuxue.smartstudy.module.assignment.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.assignment.dto.AdjustScoreRequest;
import com.zhuxue.smartstudy.module.assignment.dto.RegradeRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionAnswerSaveRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionDetailResponse;
import com.zhuxue.smartstudy.module.assignment.service.SubmissionService;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 提交与批改接口（接口清单 2.6 /submissions）。
 */
@RestController
@RequestMapping("/api/v1/submissions")
@Validated
public class SubmissionController {

    private final SubmissionService submissionService;

    public SubmissionController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<SubmissionDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(submissionService.detail(id));
    }

    @PutMapping("/{id}/answers")
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "SUBMISSION_ANSWER_SAVE", module = "ASSIGNMENT", targetType = "SUBMISSION", targetId = "#id")
    public ApiResponse<Void> saveAnswers(@PathVariable Long id,
                                         @Valid @RequestBody SubmissionAnswerSaveRequest request) {
        submissionService.saveAnswers(id, request);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "SUBMISSION_SUBMIT", module = "ASSIGNMENT", targetType = "SUBMISSION", targetId = "#id")
    public ResponseEntity<ApiResponse<Map<String, String>>> submit(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) SubmissionAnswerSaveRequest request) {
        submissionService.submit(id, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(Map.of("status", "GRADING")));
    }

    @PostMapping("/{id}/regrade")
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "SUBMISSION_REGRADE", module = "ASSIGNMENT", targetType = "SUBMISSION", targetId = "#id")
    public ResponseEntity<ApiResponse<Map<String, Long>>> regrade(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) RegradeRequest request) {
        Long taskId = submissionService.regrade(id, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(Map.of("taskId", taskId)));
    }

    /**
     * 教师人工调整单题得分（V2.11 M4）：调整分覆盖 AI 批改分计入总分。
     */
    @PutMapping("/{id}/answers/{answerId}/score")
    @PreAuthorize("hasRole('TEACHER')")
    @WebOperation(type = "SUBMISSION_ADJUST_SCORE", module = "ASSIGNMENT",
            targetType = "SUBMISSION", targetId = "#id")
    public ApiResponse<Void> adjustScore(@PathVariable Long id,
                                         @PathVariable Long answerId,
                                         @Valid @RequestBody AdjustScoreRequest request) {
        submissionService.adjustAnswerScore(id, answerId, request);
        return ApiResponse.ok();
    }
}
