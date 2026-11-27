package com.zhuxue.smartstudy.module.grading.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * error_tag 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`error_tag`")
public class ErrorTag {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 编码,如CONCEPT_MISS */
    private String code;

    private String name;

    /** 适用学科,空为通用 */
    private String subject;

    private String description;

    private Integer sortNo;

    private Integer active;

    private LocalDateTime createdAt;

}