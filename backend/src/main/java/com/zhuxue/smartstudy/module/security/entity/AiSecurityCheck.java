package com.zhuxue.smartstudy.module.security.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 业务安全检查节点（V11）。
 * 每个节点都来自后端真实执行的检查结果，不使用随机或推测数据。
 */
@Data
@TableName("`ai_security_check`")
public class AiSecurityCheck {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** QUESTION_GEN / GRADE / KG_PLAN / KG_IMAGE / CHAT */
    private String scene;

    /** AI_GENERATE_TASK / GRADE_TASK / KG_TASK / CHAT_SESSION / PREVIEW */
    private String subjectType;

    private Long subjectId;

    /** 任务内题目序号，0 表示任务级 */
    private Integer itemSeq;

    private String nodeCode;

    private String nodeName;

    /** PENDING/PASS/MASKED/BLOCKED/REVIEW/FAILED/SKIPPED */
    private String status;

    private String ruleCode;

    private String summary;

    /** 关联 security_event 编号（用于前端弹窗去重） */
    private Long eventId;

    private Long actorId;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
