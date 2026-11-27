package com.zhuxue.smartstudy.module.grading.dto;

import java.math.BigDecimal;

/**
 * AI 批改结果解析（V2.11 教师端 AI 批改增强）：统一封装分数、置信度、点评与错因标签，
 * 供自动批改（写 answer_record）与教师触发的批改任务（写 grade_task_item）复用。
 */
public record ParsedGrade(
        BigDecimal score,
        BigDecimal confidence,
        String analysis,
        Object errorTags
) {
}
