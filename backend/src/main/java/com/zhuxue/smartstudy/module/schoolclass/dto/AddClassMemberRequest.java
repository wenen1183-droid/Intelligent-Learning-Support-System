package com.zhuxue.smartstudy.module.schoolclass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 添加班级成员（接口清单 2.2）。
 */
public record AddClassMemberRequest(

        @NotNull(message = "用户ID不能为空")
        Long userId,

        @NotBlank(message = "成员角色不能为空")
        @Pattern(regexp = "STUDENT|TEACHER", message = "成员角色只能是 STUDENT/TEACHER")
        String memberRole
) {
}
