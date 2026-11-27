package com.zhuxue.smartstudy.module.assignment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 本班提交列表项（接口清单 2.6 GET /assignments/{id}/submissions）。
 */
public record SubmissionListItem(
        Long id,
        Long studentId,
        String studentName,
        Integer attemptNo,
        String status,
        BigDecimal totalScore,
        LocalDateTime submittedAt,
        LocalDateTime gradedAt,
        LocalDateTime createdAt
) {
}
