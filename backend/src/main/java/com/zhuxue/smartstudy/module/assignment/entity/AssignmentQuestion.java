package com.zhuxue.smartstudy.module.assignment.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * assignment_question 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`assignment_question`")
public class AssignmentQuestion {

    private Long assignmentId;

    private Long questionId;

    private Integer seq;

    /** 发布时快照分值 */
    private BigDecimal score;

}