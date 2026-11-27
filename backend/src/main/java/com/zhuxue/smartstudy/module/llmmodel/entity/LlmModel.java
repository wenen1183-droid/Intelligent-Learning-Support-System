package com.zhuxue.smartstudy.module.llmmodel.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * llm_model 表实体（V2.11 M1）。字段与 database/V6__llm_model_config.sql 一一对应。
 */
@Data
@TableName("`llm_model`")
public class LlmModel {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模型显示名（唯一） */
    private String name;

    /** 供应商标识，当前支持 openai-compatible */
    private String provider;

    /** OpenAI 兼容接口地址 */
    private String baseUrl;

    /** 密钥，仅后端存储与使用，禁止明文返回前端 */
    private String apiKey;

    /** 实际模型标识 */
    private String modelId;

    /** CHAT/GRADE/VARIANT/SCRIPT/VIDEO/GENERAL */
    private String scene;

    /** 1启用/0停用 */
    private Integer enabled;

    /** 1全局默认/0否，全表至多一条为 1 */
    private Integer isDefault;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
