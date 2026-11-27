package com.zhuxue.smartstudy.module.assignment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 作答保存/提交（接口清单 2.6 PUT /submissions/{id}/answers、POST /submissions/{id}/submit）。
 * 请求体禁止携带 score/confidence/review 字段，服务端只接收 questionId/answerType/studentAnswer。
 */
public record SubmissionAnswerSaveRequest(

        @NotEmpty(message = "作答内容不能为空")
        @Valid
        List<Answer> answers
) {

    public record Answer(

            @NotNull(message = "试题不能为空")
            Long questionId,

            @Pattern(regexp = "TEXT|OPTION|IMAGE", message = "作答类型仅支持 TEXT/OPTION/IMAGE")
            String answerType,

            @Size(max = 2000, message = "作答内容过长")
            String studentAnswer
    ) {
    }
}
