package com.zhuxue.smartstudy.module.knowledge.dto;

import java.util.List;

/**
 * 知识点树节点（接口清单 2.3 GET /knowledge/tree）。
 */
public record KnowledgeNode(Long id, String name, Integer level, Integer sortNo,
                            String textbookVersion, List<KnowledgeNode> children) {
}
