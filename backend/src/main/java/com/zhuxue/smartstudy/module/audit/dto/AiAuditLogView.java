package com.zhuxue.smartstudy.module.audit.dto;

import java.time.LocalDateTime;

/**
 * AI 审计日志视图（接口 2.10）。
 */
public record AiAuditLogView(Long id, String requestId, Long userId, Long sessionId, String callType,
                             String provider, String modelName, String promptInput, String modelOutput,
                             String status, String errorCode, Integer durationMs, Integer inputMasked,
                             String ip, LocalDateTime createdAt) {
}
