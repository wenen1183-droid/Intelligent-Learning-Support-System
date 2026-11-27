package com.zhuxue.smartstudy.module.grading.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * answer_error_tag 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`answer_error_tag`")
public class AnswerErrorTag {

    private Long answerId;

    private Long errorTagId;

    private Integer isPrimary;

}