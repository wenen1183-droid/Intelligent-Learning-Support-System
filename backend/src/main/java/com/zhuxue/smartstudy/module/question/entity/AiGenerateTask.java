package com.zhuxue.smartstudy.module.question.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 出题异步任务（V2.11）：逐题真实调用模型，每题状态实时落库，
 * 前端轮询即可展示真实逐题进度；关闭面板/刷新页面不影响执行。
 */
@Data
@TableName("`ai_generate_task`")
public class AiGenerateTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    /** 题库母题 ID（NULL=手动输入母题） */
    private Long sourceQuestionId;

    /** 使用的模型 ID（NULL=变式场景默认） */
    private Long modelId;

    /** PENDING/RUNNING/PARTIAL/COMPLETED/FAILED */
    private String status;

    private Integer totalItems;

    /** 已出结果题数（DONE+FAILED） */
    private Integer doneItems;

    /** 出题请求快照 JSON（母题/数量/难度/知识点） */
    private String requestJson;

    /** 校验类提示 JSON（不含逐题失败原因） */
    private String warningsJson;

    /** 是否演示模式输出 */
    private Integer demoMode;

    private String errorMsg;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
