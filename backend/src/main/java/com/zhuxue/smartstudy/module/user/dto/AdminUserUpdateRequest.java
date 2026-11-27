package com.zhuxue.smartstudy.module.user.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 后台更新用户（接口清单 2.2）：{realName,role,status,classIds[]}，字段均可空表示不修改。
 */
public record AdminUserUpdateRequest(

        @Size(max = 50, message = "姓名长度不能超过 50")
        String realName,

        @Pattern(regexp = "STUDENT|TEACHER|ADMIN", message = "角色只能是 STUDENT/TEACHER/ADMIN")
        String role,

        @Min(value = 0, message = "状态只能是 0 或 1")
        @Max(value = 1, message = "状态只能是 0 或 1")
        Integer status,

        List<Long> classIds
) {
}
