package com.zhuxue.smartstudy.common.error;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 标准错误码（接口清单 1.3）。
 */
@Getter
public enum ErrorCode {

    SUCCESS(0, HttpStatus.OK, "ok"),
    PARAM_INVALID(40001, HttpStatus.BAD_REQUEST, "参数校验失败"),
    UNAUTHORIZED(40101, HttpStatus.UNAUTHORIZED, "未认证或令牌无效"),
    TOKEN_EXPIRED(40102, HttpStatus.UNAUTHORIZED, "令牌已过期"),
    FORBIDDEN(40301, HttpStatus.FORBIDDEN, "无权限或越权访问"),
    CSRF_INVALID(40302, HttpStatus.FORBIDDEN, "CSRF 校验失败"),
    NOT_FOUND(40401, HttpStatus.NOT_FOUND, "资源不存在"),
    CONFLICT(40901, HttpStatus.CONFLICT, "状态冲突或重复提交"),
    FILE_TOO_LARGE(41301, HttpStatus.PAYLOAD_TOO_LARGE, "文件超出大小限制"),
    UNSUPPORTED_MEDIA(41501, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "文件类型不支持"),
    BUSINESS_RULE(42201, HttpStatus.UNPROCESSABLE_ENTITY, "业务规则不满足"),
    /** 稳定安全原因码：AI 输入命中提示词注入/越权指令，已在调用模型前拦截 */
    AI_INPUT_BLOCKED(42211, HttpStatus.UNPROCESSABLE_ENTITY, "AI 指令已拦截"),
    /** 稳定安全原因码：模型输出缺失/越界/结构不合法，结果未采用 */
    AI_OUTPUT_INVALID(42212, HttpStatus.UNPROCESSABLE_ENTITY, "AI 结果未通过校验"),
    /** 稳定安全原因码：待外发数据含不能安全外发的内容 */
    DATA_EXPORT_BLOCKED(42213, HttpStatus.UNPROCESSABLE_ENTITY, "这份数据未发送给 AI"),
    /** 稳定安全原因码：DOCX 文件未通过容器/结构安全检查 */
    DOCX_REJECTED(42215, HttpStatus.UNPROCESSABLE_ENTITY, "docx 文件未通过安全检查"),
    /** 稳定安全原因码：对象级授权失败（资源不属于当前账号/班级） */
    RESOURCE_ACCESS_DENIED(40311, HttpStatus.FORBIDDEN, "无权访问该资源"),
    RATE_LIMITED(42901, HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请稍后重试"),
    INTERNAL(50001, HttpStatus.INTERNAL_SERVER_ERROR, "系统内部错误"),
    AI_UNAVAILABLE(50201, HttpStatus.BAD_GATEWAY, "AI 服务暂不可用"),
    DEGRADED(50301, HttpStatus.SERVICE_UNAVAILABLE, "服务降级中"),
    AI_TIMEOUT(50401, HttpStatus.GATEWAY_TIMEOUT, "AI 调用超时");

    private final int code;
    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(int code, HttpStatus httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }
}
