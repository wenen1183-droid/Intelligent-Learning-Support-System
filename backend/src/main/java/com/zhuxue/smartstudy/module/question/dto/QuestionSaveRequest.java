package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建/更新试题（接口清单 2.4）。
 * questionType 支持规格 4.4.1 的 7 类题型。
 */
public record QuestionSaveRequest(

        @NotBlank(message = "学科不能为空")
        @Size(max = 32, message = "学科长度不能超过 32")
        String subject,

        @NotBlank(message = "题型不能为空")
        @Pattern(regexp = "SINGLE_CHOICE|MULTIPLE_CHOICE|TRUE_FALSE|FILL_BLANK|SHORT_ANSWER|READING_COMPREHENSION|TRANSLATION",
                message = "题型不合法")
        String questionType,

        @NotBlank(message = "题干不能为空")
        String stem,

        List<OptionDto> options,

        @NotBlank(message = "参考答案不能为空")
        String answer,

        @NotNull(message = "难度不能为空")
        @Min(value = 1, message = "难度只能是 1-5")
        @Max(value = 5, message = "难度只能是 1-5")
        Integer difficulty,

        List<Long> knowledgeIds,

        @Pattern(regexp = "PRIVATE|PUBLIC", message = "可见性只能是 PRIVATE/PUBLIC")
        String visibility
) {
}
