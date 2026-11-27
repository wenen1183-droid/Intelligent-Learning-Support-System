package com.zhuxue.smartstudy.audit.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * ai_audit_log 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`ai_audit_log`")
public class AiAuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** Web请求ID,服务端生成 */
    private String requestId;

    /** 用户ID(可空,系统任务) */
    private Long userId;

    private Long sessionId;

    /** LLM_CHAT/LLM_GRADE/LLM_VARIANT/VIDEO等 */
    private String callType;

    private String provider;

    private String modelName;

    /** 入参(脱敏后) */
    private String promptInput;

    /** 模型输出(脱敏后) */
    private String modelOutput;

    /** SUCCESS/FAILED/TIMEOUT/BLOCKED */
    private String status;

    private String errorCode;

    private Integer durationMs;

    /** 是否已脱敏 */
    private Integer inputMasked;

    private String ip;

    /** 上一条记录哈希,首条为64个0 */
    private String prevHash;

    /** 本条记录哈希 */
    private String recordHash;

    private LocalDateTime createdAt;

}