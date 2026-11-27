package com.zhuxue.smartstudy.module.assignment.dto;

import com.zhuxue.smartstudy.module.question.dto.OptionDto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 提交详情（接口清单 2.6 GET /submissions/{id}、VO 3.2）。
 * 学生侧 confidence/answer/reviewedScore/reviewedComment 恒为 null。
 * V2.11 M4：教师人工调分字段（reviewedScore/reviewedComment）仅教师侧返回。
 */
public record SubmissionDetailResponse(
        Long id,
        Long assignmentId,
        String assignmentTitle,
        Long studentId,
        Integer attemptNo,
        String status,
        BigDecimal totalScore,
        BigDecimal maxScore,
        LocalDateTime submittedAt,
        LocalDateTime gradedAt,
        List<AnswerView> items
) {

    public record AnswerView(
            Long answerId,
            Long questionId,
            Integer seq,
            String questionType,
            String stem,
            List<OptionDto> options,
            String answer,
            String studentAnswer,
            BigDecimal score,
            BigDecimal maxScore,
            String gradeStatus,
            String aiAnalysis,
            BigDecimal confidence,
            BigDecimal reviewedScore,
            String reviewedComment,
            List<ErrorTagView> errorTags
    ) {
    }
}
