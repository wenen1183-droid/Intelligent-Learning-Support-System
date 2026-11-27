package com.zhuxue.smartstudy.module.chat.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.util.List;

/**
 * 一轮问答结果（接口清单 2.7 POST /chat/sessions/{id}/messages）。
 * blocked=true 时 reply 为引导话术，不包含题目答案。
 * securityChecks 为本次消息真实执行的数据/指令/输出检查记录。
 */
public record ChatMessageSendResponse(
        Long messageId,
        String reply,
        boolean blocked,
        String requestId,
        List<AiSecurityCheckView> securityChecks
) {
}
