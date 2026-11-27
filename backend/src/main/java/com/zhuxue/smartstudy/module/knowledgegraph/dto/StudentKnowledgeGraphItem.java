package com.zhuxue.smartstudy.module.knowledgegraph.dto;

import java.time.LocalDateTime;

/**
 * 学生端知识图解列表项（V2.11 M5 第二步，仅展示已下发任务）。
 */
public record StudentKnowledgeGraphItem(
        Long id,
        String title,
        String className,
        String knowledgeNames,
        Integer imageCount,
        LocalDateTime publishedAt
) {
}
