package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * AI 出题保存请求（V2.11 M4 POST /questions/ai-generate/save）：
 * 教师在预览中勾选并编辑后的题目，确认保存才入库。
 */
public record AiGenerateSaveRequest(

        @NotEmpty(message = "请至少勾选一道题")
        @Valid
        List<DraftItem> items,

        Long sourceQuestionId
) {

    public record DraftItem(
            @NotBlank(message = "学科不能为空") String subject,
            @NotBlank(message = "题型不能为空") String questionType,
            @NotBlank(message = "题干不能为空") String stem,
            List<OptionDto> options,
            @NotBlank(message = "答案不能为空") String answer,
            @NotNull(message = "难度不能为空")
            @Min(value = 1, message = "难度只能是 1-5") @Max(value = 5, message = "难度只能是 1-5") Integer difficulty,
            List<Long> knowledgeIds
    ) {
    }
}
