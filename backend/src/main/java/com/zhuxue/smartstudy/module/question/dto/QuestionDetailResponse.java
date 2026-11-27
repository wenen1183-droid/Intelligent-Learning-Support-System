package com.zhuxue.smartstudy.module.question.dto;

import java.util.List;

/**
 * 试题详情（接口清单 2.4 GET /questions/{id}，仅教师可见，含答案与知识点）。
 */
public record QuestionDetailResponse(Long id, String subject, String questionType, String stem,
                                     List<OptionDto> options, String answer, Integer difficulty,
                                     String sourceType, Long sourceQuestionId, String reviewStatus,
                                     Integer status, String aiWarningsJson, List<Long> knowledgeIds,
                                     String visibility) {
}
