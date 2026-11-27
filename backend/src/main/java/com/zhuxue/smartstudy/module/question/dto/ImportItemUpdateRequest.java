package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 教师在导入预览页修正单道题目（接口清单 2.4 PUT /questions/import-tasks/{taskId}/items/{itemNo}）。
 */
public record ImportItemUpdateRequest(

        @NotBlank(message = "题干不能为空")
        String stem,

        List<OptionDto> options,

        @NotBlank(message = "参考答案不能为空")
        String answer,

        @NotBlank(message = "题型不能为空")
        @Pattern(regexp = "SINGLE_CHOICE|MULTIPLE_CHOICE|TRUE_FALSE|FILL_BLANK|SHORT_ANSWER|READING_COMPREHENSION|TRANSLATION",
                message = "题型不合法")
        String questionType,

        @NotNull(message = "难度不能为空")
        @Min(value = 1, message = "难度只能是 1-5")
        @Max(value = 5, message = "难度只能是 1-5")
        Integer difficulty,

        @Size(max = 10, message = "单题知识点最多 10 个")
        List<Long> knowledgeIds
) {
}
