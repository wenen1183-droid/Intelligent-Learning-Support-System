package com.zhuxue.smartstudy.module.user.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.user.dto.AdminUserCreateRequest;
import com.zhuxue.smartstudy.module.user.dto.AdminUserUpdateRequest;
import com.zhuxue.smartstudy.module.user.dto.ResetPasswordRequest;
import com.zhuxue.smartstudy.module.user.dto.UserDetailResponse;
import com.zhuxue.smartstudy.module.user.dto.UserListItem;
import com.zhuxue.smartstudy.module.user.service.AdminUserService;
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
 * 后台用户管理（接口清单 2.2），仅管理员可访问。
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
@Validated
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public ApiResponse<PageResult<UserListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status) {
        return ApiResponse.ok(adminUserService.page(page, size, role, keyword, status));
    }

    @PostMapping
    @WebOperation(type = "USER_CREATE", module = "ADMIN_USER", targetType = "USER")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody AdminUserCreateRequest request) {
        return ApiResponse.ok(Map.of("id", adminUserService.create(request)));
    }

    @GetMapping("/{id}")
    public ApiResponse<UserDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(adminUserService.detail(id));
    }

    @PutMapping("/{id}")
    @WebOperation(type = "USER_UPDATE", module = "ADMIN_USER", targetType = "USER", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody AdminUserUpdateRequest request) {
        adminUserService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @WebOperation(type = "USER_DISABLE", module = "ADMIN_USER", targetType = "USER", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        adminUserService.disable(id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/reset-password")
    @WebOperation(type = "USER_RESET_PASSWORD", module = "ADMIN_USER", targetType = "USER", targetId = "#id")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @Valid @RequestBody ResetPasswordRequest request) {
        adminUserService.resetPassword(id, request);
        return ApiResponse.ok();
    }
}
