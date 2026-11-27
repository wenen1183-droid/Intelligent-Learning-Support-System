package com.zhuxue.smartstudy.module.question.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 导入确认（接口清单 2.4 POST /questions/import-tasks/{taskId}/confirm）。
 */
public record ImportConfirmRequest(

        @NotEmpty(message = "请至少选择一道题目")
        List<Integer> itemNos
) {
}
