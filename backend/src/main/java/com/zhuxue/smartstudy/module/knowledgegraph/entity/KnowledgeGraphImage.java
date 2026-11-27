package com.zhuxue.smartstudy.module.knowledgegraph.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 知识图解逐张图片结果（V2.11 M5 第一步基础）。
 * 状态机支持后续“正在生成第 X 张图片，共 N 张”展示、刷新恢复与失败单独重试。
 */
@Data
@TableName("`knowledge_graph_image`")
public class KnowledgeGraphImage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    /** 第几张（1 起） */
    private Integer seq;

    /** PENDING/RUNNING/DONE/FAILED */
    private String status;

    /** 本图生成提示词（教师确认方案后写入） */
    private String prompt;

    /** 图片提示词所属方案版本（生成/重试时与实际确认版本核对） */
    private Integer planVersion;

    /** 生成图片地址（真实生成后写入） */
    private String imageUrl;

    private String errorMsg;

    /** 关联安全事件编号（提示词拦截/文件校验失败） */
    private Long securityEventId;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
