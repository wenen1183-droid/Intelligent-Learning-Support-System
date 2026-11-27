package com.zhuxue.smartstudy.module.knowledge.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 创建/更新知识点（接口清单 2.3）。
 */
public record KnowledgeSaveRequest(

        Long parentId,

        @NotBlank(message = "学科不能为空")
        @Size(max = 32, message = "学科长度不能超过 32")
        String subject,

        @NotBlank(message = "知识点名称不能为空")
        @Size(max = 128, message = "名称长度不能超过 128")
        String name,

        @NotNull(message = "层级不能为空")
        @Min(value = 1, message = "层级只能是 1-4")
        @Max(value = 4, message = "层级只能是 1-4")
        Integer level,

        @Size(max = 32, message = "教材版本长度不能超过 32")
        String textbookVersion,

        String coreContent,

        Integer sortNo
) {
}
