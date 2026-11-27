package com.zhuxue.smartstudy.module.paper.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * paper_question 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`paper_question`")
public class PaperQuestion {

    private Long paperId;

    private Long questionId;

    /** 题序 */
    private Integer seq;

    /** 本题分值 */
    private BigDecimal score;

}