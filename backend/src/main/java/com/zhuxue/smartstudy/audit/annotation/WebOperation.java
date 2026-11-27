package com.zhuxue.smartstudy.audit.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注需要写入 Web 操作日志的接口方法。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface WebOperation {

    /** 操作类型：LOGIN / SUBMIT / REVIEW / EXPORT 等，对应 web_operation_log.operation_type */
    String type();

    /** 业务模块，对应 web_operation_log.module */
    String module();

    /** 目标对象类型（可选），如 QUESTION / PAPER */
    String targetType() default "";

    /** 目标对象 ID 的 SpEL 表达式（可选），如 #id 或 #dto.questionId */
    String targetId() default "";
}
