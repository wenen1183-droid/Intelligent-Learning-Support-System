package com.zhuxue.smartstudy.module.paper.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 试卷详情（含题目与分值）。
 */
public record PaperDetailResponse(
        Long id,
        String name,
        String subject,
        BigDecimal totalScore,
        String status,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<PaperQuestionItem> items
) {
}
