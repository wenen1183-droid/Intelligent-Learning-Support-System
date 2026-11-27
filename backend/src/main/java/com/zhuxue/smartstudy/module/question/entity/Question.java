package com.zhuxue.smartstudy.module.question.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * question 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`question`")
public class Question {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 学科 */
    private String subject;

    /** SINGLE_CHOICE/MULTIPLE_CHOICE/TRUE_FALSE/FILL_BLANK/SHORT_ANSWER */
    private String questionType;

    /** 题干 */
    private String stem;

    /** 选项[{"key":"A","content":"..."}] */
    private String optionsJson;

    /** 参考答案(学生端不下发) */
    private String answer;

    /** 难度1-5 */
    private Integer difficulty;

    /** ORIGINAL/VARIANT */
    private String sourceType;

    /** 变式来源原题 */
    private Long sourceQuestionId;

    /** APPROVED/PENDING_REVIEW/REJECTED */
    private String reviewStatus;

    /** 知识点偏离告警等AI元数据 */
    private String aiWarningsJson;

    private Integer status;

    private Long createdBy;

    /** PRIVATE/PUBLIC */
    private String visibility;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}