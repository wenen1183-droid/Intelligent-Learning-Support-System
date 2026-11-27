package com.zhuxue.smartstudy.module.grading.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskApplyRequest;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskCreateRequest;
import com.zhuxue.smartstudy.module.grading.dto.GradeTaskView;
import com.zhuxue.smartstudy.module.grading.service.GradeTaskService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * V2.11 教师触发的 AI 批改任务接口（全部教师角色 + 班级权限校验 + Web 审计）。
 * 任务结果不直接覆盖成绩，需教师确认采用（apply）。
 */
@RestController
@RequestMapping("/api/v1/teacher/grade-tasks")
@PreAuthorize("hasRole('TEACHER')")
public class GradeTaskController {

    private final GradeTaskService gradeTaskService;

    public GradeTaskController(GradeTaskService gradeTaskService) {
        this.gradeTaskService = gradeTaskService;
    }

    /** 创建批改任务（单份或多份提交；重复提交进行中任务时返回既有任务，不重复创建） */
    @PostMapping
    @WebOperation(type = "GRADE_TASK_CREATE", module = "GRADE_TASK", targetType = "GRADE_TASK")
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody GradeTaskCreateRequest request) {
        return ApiResponse.ok(gradeTaskService.create(request));
    }

    /** 任务进度/结果查询（面板刷新后恢复进度） */
    @GetMapping("/{id}")
    public ApiResponse<GradeTaskView> view(@PathVariable Long id) {
        return ApiResponse.ok(gradeTaskService.view(id));
    }

    /** 按提交查询最新任务（面板重新打开后恢复进度查看） */
    @GetMapping("/latest")
    public ApiResponse<List<GradeTaskView>> latest(@RequestParam List<Long> submissionIds) {
        return ApiResponse.ok(gradeTaskService.latestBySubmissions(submissionIds));
    }

    /** 失败题目单独重试 */
    @PostMapping("/items/{itemId}/retry")
    @WebOperation(type = "GRADE_TASK_RETRY", module = "GRADE_TASK", targetType = "GRADE_TASK_ITEM", targetId = "#itemId")
    public ApiResponse<Void> retryItem(@PathVariable Long itemId) {
        gradeTaskService.retryItem(itemId);
        return ApiResponse.ok();
    }

    /** 教师确认采用批改结果（人工调整过的成绩不会被自动覆盖） */
    @PostMapping("/{id}/apply")
    @WebOperation(type = "GRADE_TASK_APPLY", module = "GRADE_TASK", targetType = "GRADE_TASK", targetId = "#id")
    public ApiResponse<Map<String, Object>> apply(@PathVariable Long id,
                                                  @RequestBody(required = false) GradeTaskApplyRequest request) {
        return ApiResponse.ok(gradeTaskService.apply(id,
                request == null ? new GradeTaskApplyRequest(null) : request));
    }
}
