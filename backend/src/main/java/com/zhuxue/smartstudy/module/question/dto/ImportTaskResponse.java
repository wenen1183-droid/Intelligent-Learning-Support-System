package com.zhuxue.smartstudy.module.question.dto;

import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 导入任务状态（接口清单 2.4 GET /questions/import-tasks/{taskId}）。
 * securityChecks 为「文件校验 → 文档解析 → 内容检查 → 教师预览 → 确认入库」的真实结果。
 */
public record ImportTaskResponse(
        Long id,
        String status,
        String fileName,
        Integer questionCount,
        String errorMsg,
        LocalDateTime createdAt,
        LocalDateTime finishedAt,
        List<AiSecurityCheckView> securityChecks
) {
}
