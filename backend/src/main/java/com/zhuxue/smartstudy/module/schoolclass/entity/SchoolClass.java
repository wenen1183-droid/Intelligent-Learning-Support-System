package com.zhuxue.smartstudy.module.schoolclass.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * school_class 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`school_class`")
public class SchoolClass {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 班级名称 */
    private String name;

    /** 年级 */
    private String grade;

    /** 学年，如2026-2027 */
    private String schoolYear;

    /** 班主任 */
    private Long headTeacherId;

    /** 1正常/0停用 */
    private Integer status;

    private LocalDateTime createdAt;

}