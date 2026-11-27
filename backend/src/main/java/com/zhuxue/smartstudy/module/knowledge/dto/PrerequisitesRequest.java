package com.zhuxue.smartstudy.module.knowledge.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 设置前置知识点（接口清单 2.3 PUT /knowledge/{id}/prerequisites）。
 */
public record PrerequisitesRequest(

        @NotNull(message = "prerequisiteIds 不能为 null")
        List<Long> prerequisiteIds
) {
}
