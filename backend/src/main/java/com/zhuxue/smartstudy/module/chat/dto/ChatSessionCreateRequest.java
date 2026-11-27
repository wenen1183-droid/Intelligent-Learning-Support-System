package com.zhuxue.smartstudy.module.chat.dto;

import jakarta.validation.constraints.Size;

/**
 * 创建答疑会话（接口清单 2.7 POST /chat/sessions）。
 * relatedQuestionId 可空；title 可空，缺省由首条消息摘要生成。
 */
public record ChatSessionCreateRequest(

        Long relatedQuestionId,

        @Size(max = 128, message = "会话标题长度不能超过 128")
        String title
) {
}
