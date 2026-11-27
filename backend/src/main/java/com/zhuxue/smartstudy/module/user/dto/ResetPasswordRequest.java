package com.zhuxue.smartstudy.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 后台重置密码（接口清单 2.2）。
 */
public record ResetPasswordRequest(

        @NotBlank(message = "新密码不能为空")
        @Size(min = 8, max = 32, message = "新密码长度需为 8-32 位")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "新密码需同时包含字母和数字")
        String newPassword
) {
}
