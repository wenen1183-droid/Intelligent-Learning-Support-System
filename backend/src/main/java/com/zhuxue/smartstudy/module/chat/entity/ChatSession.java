package com.zhuxue.smartstudy.module.chat.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * chat_session 表实体。字段与 database/V1__init_schema.sql 一一对应。
 */
@Data
@TableName("`chat_session`")
public class ChatSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long relatedQuestionId;

    /** 会话标题(首问摘要) */
    private String title;

    /** 上下文快照 */
    private String contextJson;

    /** ACTIVE/CLOSED */
    private String status;

    private LocalDateTime lastMessageAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}