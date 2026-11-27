package com.zhuxue.smartstudy.module.assignment.dto;

import java.time.LocalDateTime;

/**
 * 作业列表项（接口清单 2.6 GET /assignments）。
 */
public record AssignmentListItem(
        Long id,
        Long classId,
        String className,
        Long paperId,
        String title,
        Long teacherId,
        LocalDateTime startAt,
        LocalDateTime dueAt,
        String status,
        Integer allowLate,
        long questionCount,
        long submissionCount,
        LocalDateTime createdAt
) {
}
