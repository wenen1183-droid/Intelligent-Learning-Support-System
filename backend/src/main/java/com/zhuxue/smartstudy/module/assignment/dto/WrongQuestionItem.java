package com.zhuxue.smartstudy.module.assignment.dto;

import com.zhuxue.smartstudy.module.question.dto.OptionDto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 本人错题（接口清单 2.6 GET /me/wrong-questions）。不含参考答案。
 */
public record WrongQuestionItem(
        Long answerId,
        Long questionId,
        String subject,
        String questionType,
        String stem,
        List<OptionDto> options,
        String lastAnswer,
        BigDecimal score,
        BigDecimal maxScore,
        LocalDateTime answeredAt
) {
}
