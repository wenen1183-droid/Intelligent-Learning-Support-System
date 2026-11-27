package com.zhuxue.smartstudy.module.security.dto;

import java.time.LocalDateTime;

/**
 * AI 安全检查节点视图：只返回当前用户有权查看的任务检查结果（脱敏摘要，不含原文）。
 * displayName/category/categoryLabel 由后端按稳定节点与规则编码映射，
 * flowRecord=true 表示模型调用等流程记录，不参与安全检查通过数统计。
 */
public record AiSecurityCheckView(
        Long id,
        String scene,
        Integer itemSeq,
        String nodeCode,
        String nodeName,
        String displayName,
        String category,
        String categoryLabel,
        boolean flowRecord,
        String status,
        String statusLabel,
        String ruleCode,
        String summary,
        Long eventId,
        LocalDateTime updatedAt
) {
}
