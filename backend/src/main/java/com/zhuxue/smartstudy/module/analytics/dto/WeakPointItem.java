package com.zhuxue.smartstudy.module.analytics.dto;

import java.math.BigDecimal;

/**
 * 薄弱知识点 / 前置知识缺口。
 */
public record WeakPointItem(Long knowledgeId, String name, BigDecimal errorRate) {
}
