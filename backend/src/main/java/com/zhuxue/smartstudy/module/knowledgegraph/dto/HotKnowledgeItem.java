package com.zhuxue.smartstudy.module.knowledgegraph.dto;

/**
 * 班级高频错题知识点统计项（V2.11 M5 第二步）。
 */
public record HotKnowledgeItem(
        Long knowledgeId,
        String knowledgeName,
        Long wrongCount
) {
}
