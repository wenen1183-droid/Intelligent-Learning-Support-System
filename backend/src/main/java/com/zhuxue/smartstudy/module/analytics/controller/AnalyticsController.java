package com.zhuxue.smartstudy.module.analytics.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.analytics.dto.ClassReportResponse;
import com.zhuxue.smartstudy.module.analytics.dto.StudentReportResponse;
import com.zhuxue.smartstudy.module.analytics.dto.WeakPointItem;
import com.zhuxue.smartstudy.module.analytics.service.AnalyticsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * 学情诊断接口（原规格 4.4.5 / 接口清单 2.8）。
 * 权限由 service 判定：学生本人 / 本班教师；管理员不参与教学数据。
 */
@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/me")
    public ApiResponse<StudentReportResponse> myReport(
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(analyticsService.myReport(subject, startDate, endDate));
    }

    @GetMapping("/students/{id}")
    public ApiResponse<StudentReportResponse> studentReport(
            @PathVariable Long id,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(analyticsService.studentReport(id, subject, startDate, endDate));
    }

    @GetMapping("/classes/{id}")
    public ApiResponse<ClassReportResponse> classReport(
            @PathVariable Long id,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(analyticsService.classReport(id, subject, startDate, endDate));
    }

    @GetMapping("/classes/{id}/weak-points")
    public ApiResponse<List<WeakPointItem>> classWeakPoints(
            @PathVariable Long id,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(analyticsService.classWeakPoints(id, subject, startDate, endDate));
    }

    @GetMapping("/export")
    @com.zhuxue.smartstudy.audit.annotation.WebOperation(type = "EXPORT", module = "ANALYTICS", targetType = "CLASS")
    public ResponseEntity<byte[]> export(
            @RequestParam Long classId,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        byte[] body = analyticsService.exportCsv(classId, subject, startDate, endDate);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDispositionFormData("attachment", "analytics.csv");
        return new ResponseEntity<>(body, headers, org.springframework.http.HttpStatus.OK);
    }
}
