package com.zhuxue.smartstudy.module.question.dto;

import java.util.List;

/**
 * 导入确认结果：实际入库的试题 ID 列表。
 */
public record ImportConfirmResponse(List<Long> createdQuestionIds) {
}
