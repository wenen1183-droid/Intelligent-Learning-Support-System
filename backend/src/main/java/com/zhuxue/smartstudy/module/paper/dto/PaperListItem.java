package com.zhuxue.smartstudy.module.paper.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 试卷分页列表项（不含题目明细）。
 */
public record PaperListItem(
        Long id,
        String name,
        String subject,
        BigDecimal totalScore,
        String status,
        long questionCount,
        Long createdBy,
        LocalDateTime createdAt
) {
}
