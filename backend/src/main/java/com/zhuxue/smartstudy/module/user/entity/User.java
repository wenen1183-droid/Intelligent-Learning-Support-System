package com.zhuxue.smartstudy.module.user.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * user 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`user`")
public class User {

    /** 用户ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录账号 */
    private String account;

    /** BCrypt加盐哈希，禁止明文 */
    private String passwordHash;

    /** STUDENT/TEACHER/ADMIN */
    private String role;

    /** 姓名 */
    private String realName;

    /** 1正常/0禁用 */
    private Integer status;

    /** 最近登录时间 */
    private LocalDateTime lastLoginAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}