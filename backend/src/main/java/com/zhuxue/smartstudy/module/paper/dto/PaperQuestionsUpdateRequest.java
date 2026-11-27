package com.zhuxue.smartstudy.module.paper.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * 组卷：全量覆盖试卷题目（接口清单 2.5 PUT /papers/{id}/questions）。
 */
public record PaperQuestionsUpdateRequest(

        @NotEmpty(message = "组卷题目不能为空")
        List<@Valid Item> items
) {

    public record Item(

            @NotNull(message = "试题ID不能为空")
            Long questionId,

            @NotNull(message = "题序不能为空")
            @Min(value = 1, message = "题序从 1 开始")
            @Max(value = 200, message = "题序不能超过 200")
            Integer seq,

            @NotNull(message = "分值不能为空")
            @DecimalMin(value = "0.01", message = "分值必须大于 0")
            @DecimalMax(value = "100", message = "单题分值不能超过 100")
            @Digits(integer = 3, fraction = 2, message = "分值最多两位小数")
            BigDecimal score
    ) {
    }
}
