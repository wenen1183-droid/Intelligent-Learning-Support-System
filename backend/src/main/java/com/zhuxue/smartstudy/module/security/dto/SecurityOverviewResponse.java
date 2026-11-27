package com.zhuxue.smartstudy.module.security.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 安全中心总览：三个模块的流程节点状态 + 真实统计 + 当前环境能力说明。
 * 节点状态由真实事件与真实配置推导，不生成评分或随机数据。
 */
public record SecurityOverviewResponse(
        List<ModuleView> modules,
        Capabilities capabilities,
        LocalDateTime generatedAt
) {

    public record ModuleView(
            String key,
            String name,
            String description,
            List<NodeView> nodes,
            Stats stats
    ) {
    }

    /** status: PASS / RISK / BLOCKED / FAILED / PENDING / NOT_CHECKED */
    public record NodeView(
            String key,
            String title,
            String status,
            String statusText,
            String detail,
            long count
    ) {
    }

    public record Stats(long events7d, long blocked7d, long risk7d) {
    }

    /** 环境能力如实说明（未落实项明确标注，不做安全承诺） */
    public record Capabilities(
            boolean dataMaskingEnabled,
            boolean tlsEnabled,
            boolean keyStoredServerSide,
            String dataWindow,
            String keyStorageNote,
            String retentionNote,
            String demoDataNote
    ) {
    }
}
