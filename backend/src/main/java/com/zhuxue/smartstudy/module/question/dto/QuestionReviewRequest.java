package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 变式题审核（接口清单 2.4 POST /questions/{variantId}/review）。
 */
public record QuestionReviewRequest(

        @NotBlank(message = "审核结论不能为空")
        @Pattern(regexp = "APPROVE|REJECT", message = "审核结论只能是 APPROVE/REJECT")
        String decision,

        String comment
) {
}
