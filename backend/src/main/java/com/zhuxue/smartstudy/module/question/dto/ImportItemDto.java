package com.zhuxue.smartstudy.module.question.dto;

import java.util.List;

/**
 * docx 解析出的单道题目（预览/修正/确认的统一数据结构，以 JSON 形式落盘）。
 * blocked=true 表示原始文本命中提示注入特征，禁止进入 AI，也不允许直接确认入库。
 */
public record ImportItemDto(
        int itemNo,
        String questionType,
        String stem,
        List<OptionDto> options,
        String answer,
        Integer difficulty,
        String rawText,
        boolean blocked,
        List<String> warnings,
        List<Long> knowledgeIds
) {
}
