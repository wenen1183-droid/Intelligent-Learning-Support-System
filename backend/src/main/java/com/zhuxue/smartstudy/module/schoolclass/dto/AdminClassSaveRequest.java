package com.zhuxue.smartstudy.module.schoolclass.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 后台创建/更新班级（接口清单 2.2）。
 */
public record AdminClassSaveRequest(

        @NotBlank(message = "班级名称不能为空")
        @Size(max = 64, message = "班级名称长度不能超过 64")
        String name,

        @NotBlank(message = "年级不能为空")
        @Size(max = 20, message = "年级长度不能超过 20")
        String grade,

        @Size(max = 20, message = "学年长度不能超过 20")
        String schoolYear,

        Long headTeacherId
) {
}
