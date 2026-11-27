package com.zhuxue.smartstudy.module.knowledgegraph.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 知识图解任务（V2.11 M5 第一步基础）。
 * 新流程：班级高频错题 → 教师选择知识点 → 生成图解内容方案 → 教师确认
 * → 生成图解图片 → 自动合成 PDF → 教师预览并下发 → 学生查看。
 * 本步骤仅建立数据基础：任务创建后停留 PLANNING，不写入任何虚假生成结果。
 */
@Data
@TableName("`knowledge_graph_task`")
public class KnowledgeGraphTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 来源班级 */
    private Long classId;

    /** 创建教师 */
    private Long teacherId;

    private String title;

    /** 教师选择的知识点 ID，逗号分隔 */
    private String knowledgeIds;

    /** 来源高频错题 answer_record ID，逗号分隔（下一步接入） */
    private String sourceAnswerIds;

    /** 内容规划模型（文本类） */
    private Long contentModelId;

    /** 图像生成模型 */
    private Long imageModelId;

    /** 图解内容方案（教师确认版本） */
    private String contentPlan;

    /** 方案版本号，教师每次重新规划递增 */
    private Integer planVersion;

    private LocalDateTime planConfirmedAt;

    /** 教师确认方案时的方案版本号（生成/重试时核对所用版本） */
    private Integer confirmedPlanVersion;

    /** 计划图片数量 */
    private Integer plannedImageCount;

    /** 已完成图片数量（支持“正在生成第 X 张，共 N 张”） */
    private Integer doneImageCount;

    /** PLANNING/PLANNED/GENERATING/PARTIAL/COMPLETED/FAILED */
    private String status;

    private String errorMsg;

    /** 合成 PDF 资源地址（下一步实现） */
    private String pdfUrl;

    /** DRAFT/PUBLISHED */
    private String publishStatus;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
