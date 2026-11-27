package com.zhuxue.smartstudy.module.question.dto;

import java.util.List;

/**
 * AI 出题预览草稿（V2.11 M4）：不入库，供教师预览、编辑、勾选。
 */
public record AiQuestionDraft(
        String subject,
        String questionType,
        String stem,
        List<OptionDto> options,
        String answer,
        Integer difficulty
) {
}
