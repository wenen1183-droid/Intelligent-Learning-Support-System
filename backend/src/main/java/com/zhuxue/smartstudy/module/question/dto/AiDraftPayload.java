package com.zhuxue.smartstudy.module.question.dto;

/**
 * 出题任务中单题结果的持久化载体：题目草稿 + 是否演示模式输出。
 */
public record AiDraftPayload(AiQuestionDraft draft, boolean demo) {
}
