package com.zhuxue.smartstudy.module.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发送一轮答疑消息（接口清单 2.7 POST /chat/sessions/{id}/messages）。
 * 单条上限与 AI 适配层第二层校验保持一致（2000 字）。
 */
public record ChatMessageSendRequest(

        @NotBlank(message = "消息内容不能为空")
        @Size(max = 2000, message = "消息长度不能超过 2000 字")
        String content,

        /** 学生选择的模型 id（V2.11 M6，可选）：为空时走系统默认 CHAT 路由 */
        Long modelId
) {
}
