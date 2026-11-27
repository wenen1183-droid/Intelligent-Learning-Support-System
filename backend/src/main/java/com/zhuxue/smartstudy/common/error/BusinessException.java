package com.zhuxue.smartstudy.common.error;

import lombok.Getter;

/**
 * 业务异常：只向前端暴露错误码与安全文案，不携带堆栈、SQL、表名。
 * 安全类异常可携带安全事件编号，供前端弹窗去重与「查看处理记录」定位。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    /** 关联的安全事件编号（真实事件，可为空） */
    private Long eventId;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException withEventId(Long eventId) {
        this.eventId = eventId;
        return this;
    }

    /** 稳定的业务原因码（错误码枚举名） */
    public String getReasonCode() {
        return errorCode.name();
    }
}
