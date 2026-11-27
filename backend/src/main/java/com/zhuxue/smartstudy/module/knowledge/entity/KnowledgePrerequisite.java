package com.zhuxue.smartstudy.module.knowledge.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * knowledge_prerequisite 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`knowledge_prerequisite`")
public class KnowledgePrerequisite {

    /** 当前知识点 */
    private Long knowledgeId;

    /** 前置知识点 */
    private Long prerequisiteId;

    private LocalDateTime createdAt;

}