package com.zhuxue.smartstudy.module.chat.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * chat_message 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`chat_message`")
public class ChatMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    /** USER/ASSISTANT */
    private String role;

    /** 已过滤内容 */
    private String content;

    /** 是否因索要完整答案被拦截 */
    private Integer blocked;

    private String filterReason;

    /** 与ai_audit_log绑定 */
    private String requestId;

    private LocalDateTime createdAt;

}