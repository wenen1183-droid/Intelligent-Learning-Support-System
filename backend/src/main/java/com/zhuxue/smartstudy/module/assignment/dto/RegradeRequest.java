package com.zhuxue.smartstudy.module.assignment.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 重新批改（接口清单 2.6 POST /submissions/{id}/regrade）：questionIds 为空表示全部题目。
 */
public record RegradeRequest(

        @Size(max = 200, message = "题目数量过多")
        List<Long> questionIds
) {
}
