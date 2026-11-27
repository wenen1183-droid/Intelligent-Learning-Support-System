package com.zhuxue.smartstudy.module.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhuxue.smartstudy.audit.entity.AiAuditLog;
import com.zhuxue.smartstudy.audit.entity.WebOperationLog;
import com.zhuxue.smartstudy.audit.mapper.AiAuditLogMapper;
import com.zhuxue.smartstudy.audit.mapper.WebOperationLogMapper;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.audit.dto.AiAuditLogView;
import com.zhuxue.smartstudy.module.audit.dto.TraceResponse;
import com.zhuxue.smartstudy.module.audit.dto.WebOperationLogView;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 审计查询（接口 2.10）：AI 日志分页、Web 日志分页、requestId 双向溯源。
 */
@Service
public class AuditQueryService {

    private final AiAuditLogMapper aiAuditLogMapper;
    private final WebOperationLogMapper webOperationLogMapper;

    public AuditQueryService(AiAuditLogMapper aiAuditLogMapper,
                             WebOperationLogMapper webOperationLogMapper) {
        this.aiAuditLogMapper = aiAuditLogMapper;
        this.webOperationLogMapper = webOperationLogMapper;
    }

    public PageResult<AiAuditLogView> pageAi(int page, int size, Long userId, String callType, String status,
                                            LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<AiAuditLog> wrapper = new LambdaQueryWrapper<AiAuditLog>();
        if (userId != null) {
            wrapper.eq(AiAuditLog::getUserId, userId);
        }
        if (callType != null && !callType.isBlank()) {
            wrapper.eq(AiAuditLog::getCallType, callType.trim());
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(AiAuditLog::getStatus, status.trim());
        }
        if (startDate != null) {
            wrapper.ge(AiAuditLog::getCreatedAt, startDate.atStartOfDay());
        }
        if (endDate != null) {
            wrapper.le(AiAuditLog::getCreatedAt, endDate.atTime(LocalTime.MAX));
        }
        wrapper.orderByDesc(AiAuditLog::getId);
        Page<AiAuditLog> result = aiAuditLogMapper.selectPage(new Page<>(page, size), wrapper);
        List<AiAuditLogView> list = result.getRecords().stream().map(this::toView).toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    public PageResult<WebOperationLogView> pageWeb(int page, int size, Long userId, String operationType,
                                                   LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<WebOperationLog> wrapper = new LambdaQueryWrapper<>();
        if (userId != null) {
            wrapper.eq(WebOperationLog::getUserId, userId);
        }
        if (operationType != null && !operationType.isBlank()) {
            wrapper.eq(WebOperationLog::getOperationType, operationType.trim());
        }
        if (startDate != null) {
            wrapper.ge(WebOperationLog::getCreatedAt, startDate.atStartOfDay());
        }
        if (endDate != null) {
            wrapper.le(WebOperationLog::getCreatedAt, endDate.atTime(LocalTime.MAX));
        }
        wrapper.orderByDesc(WebOperationLog::getId);
        Page<WebOperationLog> result = webOperationLogMapper.selectPage(new Page<>(page, size), wrapper);
        List<WebOperationLogView> list = result.getRecords().stream().map(this::toView).toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    public TraceResponse trace(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "requestId 不能为空");
        }
        List<WebOperationLog> webLogs = webOperationLogMapper.selectList(
                new LambdaQueryWrapper<WebOperationLog>()
                        .eq(WebOperationLog::getRequestId, requestId.trim())
                        .orderByAsc(WebOperationLog::getId));
        List<AiAuditLog> aiLogs = aiAuditLogMapper.selectList(
                new LambdaQueryWrapper<AiAuditLog>()
                        .eq(AiAuditLog::getRequestId, requestId.trim())
                        .orderByAsc(AiAuditLog::getId));
        if (webLogs.isEmpty() && aiLogs.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "未找到该 requestId 的日志");
        }
        WebOperationLogView webLog = webLogs.isEmpty() ? null : toView(webLogs.get(0));
        return new TraceResponse(webLog, aiLogs.stream().map(this::toView).toList());
    }

    private AiAuditLogView toView(AiAuditLog log) {
        return new AiAuditLogView(log.getId(), log.getRequestId(), log.getUserId(), log.getSessionId(),
                log.getCallType(), log.getProvider(), log.getModelName(), log.getPromptInput(),
                log.getModelOutput(), log.getStatus(), log.getErrorCode(), log.getDurationMs(),
                log.getInputMasked(), log.getIp(), log.getCreatedAt());
    }

    private WebOperationLogView toView(WebOperationLog log) {
        return new WebOperationLogView(log.getId(), log.getRequestId(), log.getUserId(),
                log.getOperationType(), log.getModule(), log.getMethod(), log.getPath(),
                log.getTargetType(), log.getTargetId(), log.getStatusCode(), log.getDurationMs(),
                log.getIp(), log.getCreatedAt());
    }
}
