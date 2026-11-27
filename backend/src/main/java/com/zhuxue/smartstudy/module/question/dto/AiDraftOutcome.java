package com.zhuxue.smartstudy.module.question.dto;

/**
 * 单题生成结果（同步预览与异步出题任务共用）：draft 为题目内容，demo 表示演示模式输出。
 */
public record AiDraftOutcome(AiQuestionDraft draft, boolean demo) {
}
