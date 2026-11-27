package com.zhuxue.smartstudy.module.analytics.dto;

import java.math.BigDecimal;

/**
 * 知识点掌握统计（学情诊断）。
 */
public record KnowledgeStatItem(Long knowledgeId, String name, int totalCount, int wrongCount,
                                BigDecimal errorRate) {
}
