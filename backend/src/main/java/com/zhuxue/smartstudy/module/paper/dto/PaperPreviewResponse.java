package com.zhuxue.smartstudy.module.paper.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 组卷预览：总分校验结果。
 */
public record PaperPreviewResponse(
        Long id,
        String name,
        String subject,
        String status,
        BigDecimal storedTotalScore,
        BigDecimal computedTotalScore,
        int questionCount,
        boolean valid,
        List<String> warnings,
        List<PaperQuestionItem> items
) {
}
