package com.zhuxue.smartstudy.module.knowledge.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * knowledge 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`knowledge`")
public class Knowledge {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上级知识点 */
    private Long parentId;

    /** 学科 */
    private String subject;

    /** 知识点名称/标签 */
    private String name;

    /** 1学科/2章/3节/4知识点 */
    private Integer level;

    /** 教材版本 */
    private String textbookVersion;

    /** 核心内容 */
    private String coreContent;

    private Integer sortNo;

    /** 1启用/0停用 */
    private Integer status;

    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}