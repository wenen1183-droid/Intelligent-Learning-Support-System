package com.zhuxue.smartstudy.module.audit.dto;

import java.util.List;

/**
 * requestId 双向溯源结果。
 */
public record TraceResponse(WebOperationLogView webLog, List<AiAuditLogView> aiLogs) {
}
