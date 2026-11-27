package com.zhuxue.smartstudy.module.question.dto;

import java.util.List;

/**
 * 生成变式题结果：新题均处于 PENDING_REVIEW，未审核不得组卷。
 */
public record VariantGenerateResponse(List<Long> variantIds, List<String> warnings) {
}
