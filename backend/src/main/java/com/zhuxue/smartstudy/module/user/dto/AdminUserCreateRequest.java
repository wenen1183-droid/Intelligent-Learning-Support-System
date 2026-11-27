package com.zhuxue.smartstudy.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 后台创建用户（接口清单 2.2）：{account,realName,role,initialPassword,classIds[]}。
 */
public record AdminUserCreateRequest(

        @NotBlank(message = "账号不能为空")
        @Size(max = 64, message = "账号长度不能超过 64")
        @Pattern(regexp = "^[A-Za-z0-9_.-]+$", message = "账号仅允许字母、数字、下划线、点、横线")
        String account,

        @NotBlank(message = "姓名不能为空")
        @Size(max = 50, message = "姓名长度不能超过 50")
        String realName,

        @NotBlank(message = "角色不能为空")
        @Pattern(regexp = "STUDENT|TEACHER|ADMIN", message = "角色只能是 STUDENT/TEACHER/ADMIN")
        String role,

        @NotBlank(message = "初始密码不能为空")
        @Size(min = 8, max = 32, message = "初始密码长度需为 8-32 位")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "初始密码需同时包含字母和数字")
        String initialPassword,

        List<Long> classIds
) {
}
