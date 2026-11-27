package com.zhuxue.smartstudy.module.question.dto;

import java.time.LocalDateTime;

/**
 * 试题列表项（接口清单 2.4 GET /questions），不含答案。
 */
public record QuestionListItem(Long id, String subject, String questionType, String stem,
                               Integer difficulty, String reviewStatus, String sourceType,
                               LocalDateTime createdAt, String visibility) {
}
