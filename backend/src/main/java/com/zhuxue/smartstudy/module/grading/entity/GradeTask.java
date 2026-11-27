package com.zhuxue.smartstudy.module.grading.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 教师触发的 AI 批改任务（V2.11 教师端 AI 批改增强）。
 * 任务结果不直接覆盖成绩：教师确认采用（apply）后才写回 answer_record。
 */
@Data
@TableName("`grade_task`")
public class GradeTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 提交 ID（绑定具体作答次数） */
    private Long submissionId;

    private Long assignmentId;

    /** 触发教师 */
    private Long teacherId;

    /** 使用的模型 ID（NULL=GRADE 场景默认） */
    private Long modelId;

    /** PENDING/RUNNING/PARTIAL/COMPLETED/FAILED/APPLIED */
    private String status;

    private Integer totalItems;

    /** 已出结果题数（DONE+FAILED+SKIPPED） */
    private Integer doneItems;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
