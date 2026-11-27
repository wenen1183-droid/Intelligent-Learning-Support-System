package com.zhuxue.smartstudy.module.grading.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * answer_record 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`answer_record`")
public class AnswerRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long submissionId;

    private Long studentId;

    private Long questionId;

    /** TEXT/OPTION/IMAGE(Q5扩展位) */
    private String answerType;

    private String studentAnswer;

    /** AI得分 */
    private BigDecimal score;

    /** 置信度,仅后端写入 */
    private BigDecimal confidence;

    /** 置信度计算依据(Q7) */
    private String confidenceDetailJson;

    /** AI解析 */
    private String aiAnalysis;

    /** PENDING/GRADING/GRADED/FAILED */
    private String gradeStatus;

    /**
     * V2.11 M3 起删除待复核队列，恒为 NONE（列保留以兼容历史数据）。
     */
    private String reviewStatus;

    /** 教师人工调整得分（V2.11 M4，覆盖 AI 批改分计入总分） */
    private BigDecimal reviewedScore;

    /** 教师调整说明（V2.11 M4） */
    private String reviewedComment;

    private Long reviewedBy;

    private LocalDateTime reviewedAt;

    private LocalDateTime createdAt;

}