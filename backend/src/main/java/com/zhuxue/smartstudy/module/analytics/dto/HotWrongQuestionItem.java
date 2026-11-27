package com.zhuxue.smartstudy.module.analytics.dto;

import java.math.BigDecimal;

/**
 * 班级高频错题。
 */
public record HotWrongQuestionItem(Long questionId, String stem, int wrongCount, int totalCount,
                                   BigDecimal errorRate) {
}
