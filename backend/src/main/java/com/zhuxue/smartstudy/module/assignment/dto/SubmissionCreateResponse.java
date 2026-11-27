package com.zhuxue.smartstudy.module.assignment.dto;

/**
 * 创建提交批次响应（状态固定为 DRAFT）。
 */
public record SubmissionCreateResponse(Long submissionId, Integer attemptNo, String status) {
}
