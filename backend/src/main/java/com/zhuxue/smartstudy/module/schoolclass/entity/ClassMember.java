package com.zhuxue.smartstudy.module.schoolclass.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * class_member 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`class_member`")
public class ClassMember {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Long userId;

    /** STUDENT/TEACHER */
    private String memberRole;

    private LocalDateTime joinedAt;

}