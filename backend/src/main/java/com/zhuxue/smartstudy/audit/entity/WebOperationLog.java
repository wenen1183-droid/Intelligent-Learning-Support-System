package com.zhuxue.smartstudy.audit.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * web_operation_log 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`web_operation_log`")
public class WebOperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 全局请求ID */
    private String requestId;

    private Long userId;

    /** LOGIN/SUBMIT/REVIEW/EXPORT等 */
    private String operationType;

    private String module;

    private String method;

    /** 不含查询参数敏感值 */
    private String path;

    private String targetType;

    private String targetId;

    private Integer statusCode;

    private Integer durationMs;

    private String ip;

    private LocalDateTime createdAt;

}