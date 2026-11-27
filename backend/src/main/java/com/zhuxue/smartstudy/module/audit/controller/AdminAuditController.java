package com.zhuxue.smartstudy.module.audit.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.audit.dto.AiAuditLogView;
import com.zhuxue.smartstudy.module.audit.dto.TraceResponse;
import com.zhuxue.smartstudy.module.audit.dto.WebOperationLogView;
import com.zhuxue.smartstudy.module.audit.service.AuditQueryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 审计查询接口（原规格 4.4.6 / 接口清单 2.10），仅管理员。
 */
@RestController
@RequestMapping("/api/v1/admin/audit")
@PreAuthorize("hasRole('ADMIN')")
@Validated
public class AdminAuditController {

    private final AuditQueryService auditQueryService;

    public AdminAuditController(AuditQueryService auditQueryService) {
        this.auditQueryService = auditQueryService;
    }

    @GetMapping("/ai")
    public ApiResponse<PageResult<AiAuditLogView>> pageAi(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String callType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(auditQueryService.pageAi(page, size, userId, callType, status,
                startDate, endDate));
    }

    @GetMapping("/web")
    public ApiResponse<PageResult<WebOperationLogView>> pageWeb(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String operationType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(auditQueryService.pageWeb(page, size, userId, operationType,
                startDate, endDate));
    }

    @GetMapping("/trace")
    public ApiResponse<TraceResponse> trace(@RequestParam String requestId) {
        return ApiResponse.ok(auditQueryService.trace(requestId));
    }
}
