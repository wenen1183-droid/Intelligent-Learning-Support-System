package com.zhuxue.smartstudy.module.chat.dto;

import java.time.LocalDateTime;

/**
 * 会话详情（接口清单 2.7 GET /chat/sessions/{id}），仅元数据不含消息正文。
 */
public record ChatSessionDetailResponse(
        Long id,
        Long studentId,
        String studentName,
        Long relatedQuestionId,
        String title,
        String status,
        LocalDateTime lastMessageAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
