package com.zhuxue.smartstudy.module.question.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 出题任务题目项：逐题记录「待生成/生成中/已完成/失败」与生成结果（不入库）。
 */
@Data
@TableName("`ai_generate_task_item`")
public class AiGenerateTaskItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    /** 第几题（1 基） */
    private Integer seq;

    /** PENDING/RUNNING/DONE/FAILED */
    private String status;

    private String subject;

    private String questionType;

    /** 生成结果 JSON（AiQuestionDraft，未入库） */
    private String draftJson;

    private String errorMessage;

    /** 失败原因码：AI_INPUT_BLOCKED / AI_OUTPUT_INVALID / AI_UNAVAILABLE 等 */
    private String errorCode;

    /** 关联安全事件编号（前端按事件去重弹窗） */
    private Long securityEventId;

    /** 开始调用模型时间 */
    private LocalDateTime startedAt;

    /** 出结果时间 */
    private LocalDateTime finishedAt;
}
