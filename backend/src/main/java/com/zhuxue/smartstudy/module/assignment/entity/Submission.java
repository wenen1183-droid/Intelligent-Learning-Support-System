package com.zhuxue.smartstudy.module.assignment.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * submission 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`submission`")
public class Submission {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long assignmentId;

    private Long studentId;

    /** 第几次作答,从1开始 */
    private Integer attemptNo;

    /** DRAFT/SUBMITTED/GRADING/GRADED（V2.11 M3 起无 REVIEWING） */
    private String status;

    private BigDecimal totalScore;

    private LocalDateTime submittedAt;

    private LocalDateTime gradedAt;

    private LocalDateTime createdAt;

}