package com.zhuxue.smartstudy.module.paper.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * paper 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`paper`")
public class Paper {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String subject;

    private BigDecimal totalScore;

    /** DRAFT/PUBLISHED/ARCHIVED */
    private String status;

    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}