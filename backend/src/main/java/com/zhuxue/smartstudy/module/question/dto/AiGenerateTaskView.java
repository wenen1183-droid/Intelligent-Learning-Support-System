package com.zhuxue.smartstudy.module.question.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 出题任务视图（逐题真实状态 + 生成结果，供前端轮询展示与预览编辑）。
 * securityChecks 为后端真实执行的数据/指令/模型调用/结果校验记录。
 */
public record AiGenerateTaskView(
        Long taskId,
        Long sourceQuestionId,
        Long modelId,
        String modelName,
        String status,
        Integer totalItems,
        Integer doneItems,
        Boolean demoMode,
        List<String> warnings,
        String errorMsg,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<Item> items,
        List<AiSecurityCheckView> securityChecks
) {

    /** 单题视图：status=PENDING/RUNNING/DONE/FAILED；仅 DONE 携带生成结果 */
    public record Item(
            Long itemId,
            Integer seq,
            String status,
            String subject,
            String questionType,
            String stem,
            List<OptionDto> options,
            String answer,
            Integer difficulty,
            String errorMessage,
            Long elapsedMs,
            String errorCode,
            Long securityEventId
    ) {
    }
}
