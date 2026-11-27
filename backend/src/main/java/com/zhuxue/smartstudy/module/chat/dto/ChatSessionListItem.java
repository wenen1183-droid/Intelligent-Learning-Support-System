package com.zhuxue.smartstudy.module.chat.dto;

import java.time.LocalDateTime;

/**
 * 本人答疑会话列表项（接口清单 2.7 GET /chat/sessions）。
 */
public record ChatSessionListItem(
        Long id,
        String title,
        Long relatedQuestionId,
        String status,
        LocalDateTime lastMessageAt,
        LocalDateTime createdAt
) {
}
