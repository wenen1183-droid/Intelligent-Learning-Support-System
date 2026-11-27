package com.zhuxue.smartstudy.module.assignment.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 教师人工调整单题得分（V2.11 M4 PUT /submissions/{id}/answers/{answerId}/score）。
 * 调整分写入 reviewed_score，覆盖 AI 批改分计入总分。
 */
public record AdjustScoreRequest(
        @NotNull(message = "得分不能为空")
        @DecimalMin(value = "0", message = "得分不能为负")
        @DecimalMax(value = "999", message = "得分超出上限")
        BigDecimal score,
        String comment
) {
}
