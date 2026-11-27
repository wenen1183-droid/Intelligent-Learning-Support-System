package com.zhuxue.smartstudy.module.chat.dto;

import java.time.LocalDateTime;

/**
 * 会话消息项（接口清单 2.7 GET /chat/sessions/{id}/messages）。
 */
public record ChatMessageItem(
        Long id,
        String role,
        String content,
        Boolean blocked,
        String filterReason,
        String requestId,
        LocalDateTime createdAt
) {
}
