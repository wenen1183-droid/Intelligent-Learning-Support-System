package com.zhuxue.smartstudy.module.question.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.util.List;

/**
 * AI 出题预览结果（V2.11 M4）：草稿列表 + 警告 + 演示模式标记 + 本次请求的真实安全检查记录。
 */
public record AiGeneratePreviewResponse(
        List<AiQuestionDraft> drafts,
        List<String> warnings,
        boolean demoMode,
        List<AiSecurityCheckView> securityChecks
) {
}
