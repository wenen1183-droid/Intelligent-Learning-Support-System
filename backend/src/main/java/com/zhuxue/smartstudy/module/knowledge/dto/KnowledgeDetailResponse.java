package com.zhuxue.smartstudy.module.knowledge.dto;

import java.util.List;

/**
 * 知识点详情（接口清单 2.3 GET /knowledge/{id}），含前置关系。
 */
public record KnowledgeDetailResponse(Long id, Long parentId, String parentName, String subject, String name,
                                     Integer level, String textbookVersion, String coreContent,
                                     Integer sortNo, Integer status, List<Brief> prerequisites) {

    public record Brief(Long id, String name, Integer level) {
    }
}
