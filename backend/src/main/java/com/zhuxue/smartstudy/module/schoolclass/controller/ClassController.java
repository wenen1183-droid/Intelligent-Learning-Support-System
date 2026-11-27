package com.zhuxue.smartstudy.module.schoolclass.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.module.schoolclass.dto.MyClassItem;
import com.zhuxue.smartstudy.module.schoolclass.service.ClassService;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 本人班级（接口清单 2.2 GET /classes/my），供作业、学情、AI 知识图解页面使用。
 */
@RestController
@RequestMapping("/api/v1/classes")
@PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
public class ClassController {

    private final ClassService classService;

    public ClassController(ClassService classService) {
        this.classService = classService;
    }

    @GetMapping("/my")
    public ApiResponse<List<MyClassItem>> my() {
        return ApiResponse.ok(classService.myClasses(SecurityUtils.currentUserId()));
    }
}
