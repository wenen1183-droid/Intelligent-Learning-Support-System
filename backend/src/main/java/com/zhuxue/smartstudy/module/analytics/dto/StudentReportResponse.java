package com.zhuxue.smartstudy.module.analytics.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 学生个人学情报告（原规格 4.4.5）。
 */
public record StudentReportResponse(Long studentId, String studentName, String subject,
                                    int totalAnswers, int wrongAnswers, BigDecimal errorRate,
                                    List<KnowledgeStatItem> knowledgeStats,
                                    List<ErrorTagStatItem> errorTagDistribution,
                                    List<WeakPointItem> weakPoints,
                                    List<WeakPointItem> prerequisiteGaps,
                                    String advice,
                                    List<Long> recommendedQuestionIds) {
}
