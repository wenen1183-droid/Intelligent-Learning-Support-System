package com.zhuxue.smartstudy.module.security.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.security.dto.SecurityEventView;
import com.zhuxue.smartstudy.module.security.dto.SecurityOverviewResponse;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 安全中心接口（V2.11）：
 * 总览仅管理员可查看；事件列表按角色过滤（教师/学生只看自身操作相关事件），详情仅管理员或本人。
 */
@RestController
@RequestMapping("/api/v1/security")
@PreAuthorize("hasAnyRole('ADMIN','TEACHER','STUDENT')")
@Validated
public class SecurityCenterController {

    private final SecurityEventService securityEventService;

    public SecurityCenterController(SecurityEventService securityEventService) {
        this.securityEventService = securityEventService;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<SecurityOverviewResponse> overview() {
        return ApiResponse.ok(securityEventService.overview());
    }

    @GetMapping("/events")
    public ApiResponse<PageResult<SecurityEventView>> events(
            @RequestParam(required = false) String module,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(securityEventService.page(module, page, size));
    }

    @GetMapping("/events/{id}")
    public ApiResponse<SecurityEventView> detail(@PathVariable Long id) {
        return ApiResponse.ok(securityEventService.detail(id));
    }
}
