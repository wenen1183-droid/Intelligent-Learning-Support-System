package com.zhuxue.smartstudy.module.schoolclass.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.schoolclass.dto.AddClassMemberRequest;
import com.zhuxue.smartstudy.module.schoolclass.dto.AdminClassSaveRequest;
import com.zhuxue.smartstudy.module.schoolclass.dto.ClassListItem;
import com.zhuxue.smartstudy.module.schoolclass.dto.ClassMemberItem;
import com.zhuxue.smartstudy.module.schoolclass.service.ClassService;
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

import java.util.List;
import java.util.Map;

/**
 * 后台班级与成员管理（接口清单 2.2），仅管理员可访问。
 */
@RestController
@RequestMapping("/api/v1/admin/classes")
@PreAuthorize("hasRole('ADMIN')")
@Validated
public class AdminClassController {

    private final ClassService classService;

    public AdminClassController(ClassService classService) {
        this.classService = classService;
    }

    @GetMapping
    public ApiResponse<PageResult<ClassListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(classService.page(page, size, keyword));
    }

    @PostMapping
    @WebOperation(type = "CLASS_CREATE", module = "ADMIN_CLASS", targetType = "CLASS")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody AdminClassSaveRequest request) {
        return ApiResponse.ok(Map.of("id", classService.create(request)));
    }

    @PutMapping("/{id}")
    @WebOperation(type = "CLASS_UPDATE", module = "ADMIN_CLASS", targetType = "CLASS", targetId = "#id")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody AdminClassSaveRequest request) {
        classService.update(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @WebOperation(type = "CLASS_DISABLE", module = "ADMIN_CLASS", targetType = "CLASS", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        classService.disable(id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/members")
    public ApiResponse<List<ClassMemberItem>> members(@PathVariable Long id,
                                                      @RequestParam(required = false) String memberRole) {
        return ApiResponse.ok(classService.members(id, memberRole));
    }

    @PostMapping("/{id}/members")
    @WebOperation(type = "CLASS_MEMBER_ADD", module = "ADMIN_CLASS", targetType = "CLASS", targetId = "#id")
    public ApiResponse<Void> addMember(@PathVariable Long id, @Valid @RequestBody AddClassMemberRequest request) {
        classService.addMember(id, request);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}/members/{userId}")
    @WebOperation(type = "CLASS_MEMBER_REMOVE", module = "ADMIN_CLASS", targetType = "CLASS", targetId = "#id")
    public ApiResponse<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        classService.removeMember(id, userId);
        return ApiResponse.ok();
    }
}
