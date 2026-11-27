package com.zhuxue.smartstudy.module.knowledgegraph.dto;

/**
 * 知识图解资源文件载荷（代理下载用，V2.11 M5 第二步）。
 * 供应商临时 URL 不直接暴露给前端，前端统一经代理接口按 ID 获取。
 */
public record FilePayload(
        byte[] content,
        String mimeType,
        String fileName
) {
}
