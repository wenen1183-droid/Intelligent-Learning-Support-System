package com.zhuxue.smartstudy.module.security.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 安全事件（V2.11 安全中心）：仅记录真实发生的安全事件，
 * module 区分数据安全 / 模型安全 / 应用安全，subject 关联真实业务任务编号。
 */
@Data
@TableName("`security_event`")
public class SecurityEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** DATA / MODEL / APP */
    private String module;

    /** 事件类别（ACCESS_DENIED / AI_INPUT_BLOCKED / AI_CALL_FAILED 等） */
    private String category;

    /** 命中规则编码 */
    private String ruleCode;

    /** LOW / MEDIUM / HIGH */
    private String severity;

    /** ALLOW / MASK / BLOCK / MANUAL */
    private String action;

    /** PASS / RISK / BLOCKED / FAILED / PENDING */
    private String status;

    /** 关联对象类型：AI_GENERATE_TASK / GRADE_TASK / KG_TASK / USER */
    private String subjectType;

    private Long subjectId;

    private Long actorId;

    private String actorRole;

    private String requestId;

    /** 脱敏后的来源 IP */
    private String ipMasked;

    /** 事件摘要（不含敏感原文） */
    private String summary;

    /** 脱敏后的处置详情 JSON */
    private String detailJson;

    private LocalDateTime createdAt;
}
