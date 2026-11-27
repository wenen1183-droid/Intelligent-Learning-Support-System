package com.zhuxue.smartstudy.module.paper.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 创建/更新试卷（接口清单 2.5）。
 */
public record PaperSaveRequest(

        @NotBlank(message = "试卷名称不能为空")
        @Size(max = 128, message = "试卷名称长度不能超过 128")
        String name,

        @NotBlank(message = "学科不能为空")
        @Size(max = 32, message = "学科长度不能超过 32")
        String subject,

        @Pattern(regexp = "DRAFT|PUBLISHED|ARCHIVED", message = "试卷状态不合法")
        String status
) {
}
