package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 选项（选择题）：{"key":"A","content":"..."}。
 */
public record OptionDto(

        @NotBlank(message = "选项标识不能为空")
        @Size(max = 8, message = "选项标识过长")
        String key,

        @NotBlank(message = "选项内容不能为空")
        String content
) {
}
