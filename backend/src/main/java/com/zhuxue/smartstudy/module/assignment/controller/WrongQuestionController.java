package com.zhuxue.smartstudy.module.assignment.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.assignment.dto.WrongQuestionItem;
import com.zhuxue.smartstudy.module.assignment.service.WrongQuestionService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本人错题本（接口清单 2.6 GET /me/wrong-questions），仅学生本人。
 */
@RestController
@RequestMapping("/api/v1/me/wrong-questions")
@PreAuthorize("hasRole('STUDENT')")
@Validated
public class WrongQuestionController {

    private final WrongQuestionService wrongQuestionService;

    public WrongQuestionController(WrongQuestionService wrongQuestionService) {
        this.wrongQuestionService = wrongQuestionService;
    }

    @GetMapping
    public ApiResponse<PageResult<WrongQuestionItem>> wrongQuestions(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Long knowledgeId) {
        return ApiResponse.ok(wrongQuestionService.wrongQuestions(page, size, knowledgeId));
    }
}
