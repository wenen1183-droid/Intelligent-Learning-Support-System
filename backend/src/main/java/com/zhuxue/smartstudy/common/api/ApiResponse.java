package com.zhuxue.smartstudy.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.zhuxue.smartstudy.common.request.RequestContext;

import java.time.Instant;

/**
 * 统一响应体（接口清单 1.2）：code / message / data / requestId / timestamp。
 * 安全类错误额外返回稳定原因码与安全事件编号，页面据此弹出对应的安全提示并去重。
 */
public record ApiResponse<T>(int code, String message,
                             @JsonInclude(JsonInclude.Include.ALWAYS) T data,
                             String requestId,
                             String reasonCode,
                             Long eventId,
                             Instant timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, RequestContext.getRequestId(), null, null, Instant.now());
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> error(int code, String message) {
        return new ApiResponse<>(code, message, null, RequestContext.getRequestId(), null, null, Instant.now());
    }

    public static <T> ApiResponse<T> error(int code, String message, String reasonCode, Long eventId) {
        return new ApiResponse<>(code, message, null, RequestContext.getRequestId(),
                reasonCode, eventId, Instant.now());
    }
}
