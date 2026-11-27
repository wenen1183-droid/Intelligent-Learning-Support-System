package com.zhuxue.smartstudy.module.audit.dto;

import java.time.LocalDateTime;

/**
 * Web 操作日志视图（接口 2.10）。
 */
public record WebOperationLogView(Long id, String requestId, Long userId, String operationType,
                                  String module, String method, String path, String targetType,
                                  String targetId, Integer statusCode, Integer durationMs,
                                  String ip, LocalDateTime createdAt) {
}
