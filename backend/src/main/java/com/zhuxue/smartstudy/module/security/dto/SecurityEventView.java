package com.zhuxue.smartstudy.module.security.dto;

import java.time.LocalDateTime;

/**
 * 安全事件视图（列表与详情共用；不含敏感原文，IP 已脱敏）。
 */
public record SecurityEventView(
        Long id,
        String module,
        String category,
        String ruleCode,
        String severity,
        String action,
        String status,
        String subjectType,
        Long subjectId,
        Long actorId,
        String actorName,
        String actorRole,
        String requestId,
        String ipMasked,
        String summary,
        String detailJson,
        LocalDateTime createdAt
) {
}
