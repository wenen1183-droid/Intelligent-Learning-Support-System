package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 生成变式题（接口清单 2.4 POST /questions/{id}/variants）。
 */
public record VariantGenerateRequest(

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量需为 1-10")
        @Max(value = 10, message = "数量需为 1-10")
        Integer count,

        List<Long> knowledgeIds,

        @Valid
        DifficultyRange difficultyRange
) {

    public record DifficultyRange(
            @Min(value = 1, message = "难度只能是 1-5") @Max(value = 5, message = "难度只能是 1-5") Integer min,
            @Min(value = 1, message = "难度只能是 1-5") @Max(value = 5, message = "难度只能是 1-5") Integer max) {
    }
}
