package com.zhuxue.smartstudy.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.zhuxue.smartstudy.ai.gateway.AiCallType;
import com.zhuxue.smartstudy.audit.entity.AiAuditLog;
import com.zhuxue.smartstudy.audit.mapper.AiAuditLogMapper;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.infra.util.MaskUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * AI 审计落库（规格 6.5：只增不改，哈希链防篡改）。
 * <p>
 * record_hash = SHA256(规范化字段串 + prev_hash)，prev_hash 为上一条记录的 record_hash，
 * 首条记录 prev_hash 为 64 个 "0"。应用账号对该表仅 INSERT/SELECT，DB 层禁止 UPDATE/DELETE。
 * <p>
 * 审计写失败不阻断业务，但记录 ERROR 日志告警。
 */
@Service
public class AiAuditService {

    private static final Logger log = LoggerFactory.getLogger(AiAuditService.class);

    private static final String GENESIS_HASH = "0".repeat(64);
    private static final int AUDIT_TEXT_LIMIT = 8000;

    private final AiAuditLogMapper auditLogMapper;

    /** 串行化链尾读取与写入，保证单机部署下哈希链连续 */
    private final ReentrantLock chainLock = new ReentrantLock();

    public AiAuditService(AiAuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    public void record(AiCallType callType, Long sessionId, String provider, String modelName,
                       String promptInput, String modelOutput, String status,
                       String errorCode, Integer durationMs) {
        chainLock.lock();
        try {
            LocalDateTime now = LocalDateTime.now();
            String prevHash = lastRecordHash();
            String maskedInput = MaskUtils.mask(truncate(promptInput));
            String maskedOutput = MaskUtils.mask(truncate(modelOutput));
            // 异步线程可能没有请求上下文，此处兜底生成 request_id，保证非空约束
            String requestId = RequestContext.getRequestId();
            if (requestId == null || requestId.isBlank()) {
                requestId = UUID.randomUUID().toString().replace("-", "");
            }
            Long userId = RequestContext.getUserId();
            String recordHash = computeHash(requestId, userId, callType, sessionId, provider, modelName,
                    maskedInput, maskedOutput, status, errorCode, durationMs, prevHash, now);

            AiAuditLog entity = new AiAuditLog();
            entity.setRequestId(requestId);
            entity.setUserId(userId);
            entity.setSessionId(sessionId);
            entity.setCallType(callType.getCode());
            entity.setProvider(provider);
            entity.setModelName(modelName);
            entity.setPromptInput(maskedInput);
            entity.setModelOutput(maskedOutput);
            entity.setStatus(status);
            entity.setErrorCode(errorCode);
            entity.setDurationMs(durationMs);
            entity.setInputMasked(1);
            entity.setIp(RequestContext.getIp());
            entity.setPrevHash(prevHash);
            entity.setRecordHash(recordHash);
            entity.setCreatedAt(now);
            auditLogMapper.insert(entity);
        } catch (Exception e) {
            log.error("AI 审计落库失败 callType={} status={}", callType.getCode(), status, e);
        } finally {
            chainLock.unlock();
        }
    }

    private String lastRecordHash() {
        List<AiAuditLog> list = auditLogMapper.selectList(new QueryWrapper<AiAuditLog>()
                .select("record_hash")
                .orderByDesc("id")
                .last("LIMIT 1"));
        return list.isEmpty() ? GENESIS_HASH : list.get(0).getRecordHash();
    }

    private String computeHash(String requestId, Long userId, AiCallType callType, Long sessionId,
                               String provider, String modelName, String promptInput, String modelOutput,
                               String status, String errorCode, Integer durationMs, String prevHash,
                               LocalDateTime createdAt) {
        String canonical = String.join("|",
                nvl(requestId),
                nvl(userId),
                nvl(sessionId),
                callType.getCode(),
                nvl(provider),
                nvl(modelName),
                sha256Hex(nvl(promptInput)),
                sha256Hex(nvl(modelOutput)),
                nvl(status),
                nvl(errorCode),
                nvl(durationMs),
                prevHash,
                createdAt.toString());
        return sha256Hex(canonical);
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String truncate(String text) {
        return text != null && text.length() > AUDIT_TEXT_LIMIT ? text.substring(0, AUDIT_TEXT_LIMIT) : text;
    }

    private static String nvl(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
