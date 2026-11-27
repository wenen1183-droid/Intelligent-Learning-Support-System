package com.zhuxue.smartstudy.module.assignment.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * assignment 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`assignment`")
public class Assignment {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 布置班级 */
    private Long classId;

    /** 来源试卷(可空) */
    private Long paperId;

    private String title;

    private String description;

    /** 布置教师 */
    private Long teacherId;

    private LocalDateTime startAt;

    /** 截止时间 */
    private LocalDateTime dueAt;

    /** DRAFT/PUBLISHED/CLOSED */
    private String status;

    /** 是否允许逾期提交 */
    private Integer allowLate;

    /**
     * V2.11 主观题批改方式：MANUAL=教师手动 / ON_DEMAND=教师选择题目后触发AI / AUTO=提交后自动AI。
     * 历史作业为 AUTO（不批量改写）。
     */
    private String subjectiveGradeMode;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}