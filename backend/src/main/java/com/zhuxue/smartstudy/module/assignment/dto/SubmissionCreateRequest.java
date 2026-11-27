package com.zhuxue.smartstudy.module.assignment.dto;

import jakarta.validation.constraints.Min;

/**
 * 创建提交批次（接口清单 2.6 POST /assignments/{id}/submissions）。
 * attemptNo 可空，缺省为当前最大作答序号 + 1（Q24）。
 */
public record SubmissionCreateRequest(

        @Min(value = 1, message = "作答序号从 1 开始")
        Integer attemptNo
) {
}
