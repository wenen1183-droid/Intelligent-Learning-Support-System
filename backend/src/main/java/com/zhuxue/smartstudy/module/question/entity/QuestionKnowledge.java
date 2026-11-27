package com.zhuxue.smartstudy.module.question.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * question_knowledge 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`question_knowledge`")
public class QuestionKnowledge {

    private Long questionId;

    private Long knowledgeId;

    /** 是否主知识点 */
    private Integer isPrimary;

}