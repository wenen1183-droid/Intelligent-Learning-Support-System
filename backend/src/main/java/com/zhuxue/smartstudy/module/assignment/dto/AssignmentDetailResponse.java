package com.zhuxue.smartstudy.module.assignment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 作业详情（接口清单 2.6 GET /assignments/{id}）。
 * submission 仅学生侧返回最近一次作答概要；教师侧为 null。
 */
public record AssignmentDetailResponse(
        Long id,
        Long classId,
        String className,
        Long paperId,
        String title,
        String description,
        Long teacherId,
        LocalDateTime startAt,
        LocalDateTime dueAt,
        String status,
        Integer allowLate,
        /** V2.11 主观题批改方式：MANUAL / ON_DEMAND / AUTO */
        String subjectiveGradeMode,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<AssignmentQuestionView> items,
        SubmissionBrief submission
) {

    public record SubmissionBrief(Long submissionId, Integer attemptNo, String status, BigDecimal totalScore) {
    }
}
