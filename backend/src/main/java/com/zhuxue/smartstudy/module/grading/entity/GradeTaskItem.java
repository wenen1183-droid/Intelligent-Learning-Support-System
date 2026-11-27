package com.zhuxue.smartstudy.module.grading.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 批改任务题目项（V2.11）：逐题记录 AI 结果与状态，供进度可视化与确认采用。
 */
@Data
@TableName("`grade_task_item`")
public class GradeTaskItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long answerRecordId;

    private Long questionId;

    /** 题目在作业中的序号 */
    private Integer seq;

    /** PENDING/RUNNING/DONE/FAILED/SKIPPED */
    private String status;

    /** AI 批改得分（任务结果，待教师采用） */
    private BigDecimal score;

    private BigDecimal confidence;

    /** AI 点评（含扣分原因/错因/建议） */
    private String analysis;

    private String errorTagsJson;

    /** 失败/跳过原因 */
    private String errorMessage;

    /** 失败原因码：AI_INPUT_BLOCKED / AI_OUTPUT_INVALID / DATA_EXPORT_BLOCKED / AI_UNAVAILABLE 等 */
    private String errorCode;

    /** 关联安全事件编号（前端按事件去重弹窗） */
    private Long securityEventId;

    private LocalDateTime gradedAt;
}
