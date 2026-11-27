package com.zhuxue.smartstudy.module.analytics.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 班级学情报表（原规格 4.4.5）。
 */
public record ClassReportResponse(Long classId, String className, String subject, int studentCount,
                                  int totalAnswers, int wrongAnswers, BigDecimal errorRate,
                                  List<KnowledgeStatItem> knowledgeStats,
                                  List<WeakPointItem> weakPoints,
                                  List<HotWrongQuestionItem> hotWrongQuestions) {
}
