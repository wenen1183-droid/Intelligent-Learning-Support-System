package com.zhuxue.smartstudy.module.question.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * question_import_task 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`question_import_task`")
public class QuestionImportTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long uploaderId;

    private Long fileId;

    /** PENDING/PARSING/PARSED/CONFIRMED/FAILED */
    private String status;

    /** 结构化解析结果路径 */
    private String parsedResultPath;

    private Integer questionCount;

    private String errorMsg;

    private LocalDateTime createdAt;

    private LocalDateTime finishedAt;

}