package com.zhuxue.smartstudy.module.grading.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * V2.11 教师触发的 AI 批改任务视图（进度查询 / 结果确认）。
 * securityChecks 为后端真实执行的数据/指令/调用/结果检查记录。
 */
public record GradeTaskView(
        Long id,
        Long submissionId,
        Long assignmentId,
        Long modelId,
        String modelName,
        String status,
        Integer totalItems,
        Integer doneItems,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        SubmissionBrief submission,
        List<ItemView> items,
        List<AiSecurityCheckView> securityChecks
) {

    public record SubmissionBrief(
            Long submissionId,
            Integer attemptNo,
            String studentName,
            String assignmentTitle
    ) {
    }

    public record ItemView(
            Long itemId,
            Long questionId,
            Integer seq,
            String questionType,
            String stemBrief,
            String studentAnswer,
            BigDecimal maxScore,
            /** 当前 answer_record 得分（教师人工调整分优先） */
            BigDecimal currentScore,
            String currentGradeStatus,
            boolean teacherAdjusted,
            String itemStatus,
            BigDecimal newScore,
            BigDecimal confidence,
            String analysis,
            String errorMessage,
            String errorCode,
            Long securityEventId
    ) {
    }
}
