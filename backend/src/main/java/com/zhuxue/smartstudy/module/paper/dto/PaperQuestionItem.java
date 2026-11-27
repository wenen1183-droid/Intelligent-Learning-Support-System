package com.zhuxue.smartstudy.module.paper.dto;

import java.math.BigDecimal;

/**
 * 试卷中的一道题（题序 + 分值 + 题目摘要）。
 */
public record PaperQuestionItem(
        Long questionId,
        Integer seq,
        BigDecimal score,
        String questionType,
        String stem,
        Integer difficulty,
        String reviewStatus
) {
}
