package com.zhuxue.smartstudy.audit.service;

import com.zhuxue.smartstudy.audit.entity.WebOperationLog;
import com.zhuxue.smartstudy.audit.mapper.WebOperationLogMapper;
import com.zhuxue.smartstudy.common.request.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Web 操作日志落库（web_operation_log，应用账号仅 INSERT/SELECT）。
 * request_id 与 ai_audit_log 同源，支持双向关联追溯。
 */
@Service
public class WebOperationLogService {

    private static final Logger log = LoggerFactory.getLogger(WebOperationLogService.class);

    private final WebOperationLogMapper operationLogMapper;

    public WebOperationLogService(WebOperationLogMapper operationLogMapper) {
        this.operationLogMapper = operationLogMapper;
    }

    public void record(String operationType, String module, String method, String path,
                       String targetType, String targetId, Integer statusCode, Integer durationMs) {
        try {
            WebOperationLog entity = new WebOperationLog();
            entity.setRequestId(RequestContext.getRequestId());
            entity.setUserId(RequestContext.getUserId());
            entity.setOperationType(operationType);
            entity.setModule(module);
            entity.setMethod(method);
            entity.setPath(path);
            entity.setTargetType(targetType);
            entity.setTargetId(targetId);
            entity.setStatusCode(statusCode);
            entity.setDurationMs(durationMs);
            entity.setIp(RequestContext.getIp());
            entity.setCreatedAt(LocalDateTime.now());
            operationLogMapper.insert(entity);
        } catch (Exception e) {
            log.error("Web 操作日志落库失败 operationType={} path={}", operationType, path, e);
        }
    }
}
