package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 可视化 AI 出题预览请求（V2.11 M4 POST /questions/ai-generate/preview）。
 * 母题来源二选一：sourceQuestionId（题库母题）或 source（手动输入母题）。
 */
public record AiGeneratePreviewRequest(

        Long sourceQuestionId,

        @Valid
        SourceQuestion source,

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量需为 1-10")
        @Max(value = 10, message = "数量需为 1-10")
        Integer count,

        List<Long> knowledgeIds,

        @Valid
        DifficultyRange difficultyRange,

        Long modelId
) {

    public record SourceQuestion(
            @NotBlank(message = "学科不能为空") String subject,
            @NotBlank(message = "题型不能为空") String questionType,
            @NotBlank(message = "题干不能为空") String stem,
            List<OptionDto> options,
            String answer
    ) {
    }

    public record DifficultyRange(
            @Min(value = 1, message = "难度只能是 1-5") @Max(value = 5, message = "难度只能是 1-5") Integer min,
            @Min(value = 1, message = "难度只能是 1-5") @Max(value = 5, message = "难度只能是 1-5") Integer max) {
    }
}
