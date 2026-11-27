package com.zhuxue.smartstudy.common.error;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理：任何异常都不向前端返回堆栈、SQL、表名或内部路径（需求规格 4.9.4）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final SecurityEventService securityEventService;

    public GlobalExceptionHandler(SecurityEventService securityEventService) {
        this.securityEventService = securityEventService;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        ErrorCode code = ex.getErrorCode();
        Long eventId = ex.getEventId() != null ? ex.getEventId() : recordByErrorCode(code, ex.getMessage());
        return ResponseEntity.status(code.getHttpStatus())
                .body(ApiResponse.error(code.getCode(), ex.getMessage(), ex.getReasonCode(), eventId));
    }

    /** 按真实错误码记录应用安全事件（仅记录安全相关错误码，参数类错误不产生噪音事件），返回事件编号 */
    private Long recordByErrorCode(ErrorCode code, String message) {
        return switch (code) {
            case UNAUTHORIZED, TOKEN_EXPIRED -> securityEventService.record(
                    SecurityEventService.MODULE_APP, "AUTH_FAIL", "AUTH_INVALID_CREDENTIAL",
                    "MEDIUM", "BLOCK", "RISK", null, null, "登录或令牌校验失败");
            case FORBIDDEN -> securityEventService.record(
                    SecurityEventService.MODULE_APP, "ACCESS_DENIED", "AUTHZ_OBJECT_DENIED",
                    "HIGH", "BLOCK", "BLOCKED", null, null,
                    "越权访问被拦截：" + (message == null ? "无权限" : message));
            case RESOURCE_ACCESS_DENIED -> securityEventService.record(
                    SecurityEventService.MODULE_APP, "ACCESS_DENIED", "AUTHZ_RESOURCE_DENIED",
                    "HIGH", "BLOCK", "BLOCKED", null, null,
                    "对象级授权被拒绝：" + (message == null ? "资源不属于当前账号" : message));
            case CSRF_INVALID -> securityEventService.record(
                    SecurityEventService.MODULE_APP, "CSRF_REJECTED", "CSRF_TOKEN_INVALID",
                    "MEDIUM", "BLOCK", "BLOCKED", null, null, "CSRF 校验失败");
            case RATE_LIMITED -> securityEventService.record(
                    SecurityEventService.MODULE_APP, "RATE_LIMITED", "RATE_LIMIT_EXCEEDED",
                    "MEDIUM", "BLOCK", "BLOCKED", null, null, "频率限制触发：" +
                            (message == null ? "请求过于频繁" : message));
            case FILE_TOO_LARGE -> securityEventService.record(
                    SecurityEventService.MODULE_DATA, "FILE_REJECTED", "FILE_SIZE_LIMIT",
                    "MEDIUM", "BLOCK", "BLOCKED", null, null, "上传文件超出大小限制，已拒绝");
            case UNSUPPORTED_MEDIA -> securityEventService.record(
                    SecurityEventService.MODULE_DATA, "FILE_REJECTED", "FILE_TYPE_UNSUPPORTED",
                    "MEDIUM", "BLOCK", "BLOCKED", null, null, "上传文件类型不支持，已拒绝");
            case DOCX_REJECTED -> securityEventService.record(
                    SecurityEventService.MODULE_DATA, "FILE_REJECTED", "DOCX_STRUCTURE_INVALID",
                    "HIGH", "BLOCK", "BLOCKED", null, null,
                    "docx 文件未通过容器/结构安全检查，已在解析前拒绝：" +
                            (message == null ? "文件不安全" : message));
            default -> null;
        };
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraint(ConstraintViolationException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "参数校验失败"));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "请求体格式不正确"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        log.warn("不支持的媒体类型 requestId={} contentType={}", RequestContext.getRequestId(), ex.getContentType());
        return ResponseEntity.status(ErrorCode.UNSUPPORTED_MEDIA.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.UNSUPPORTED_MEDIA.getCode(), "不支持的请求 Content-Type，请使用 application/json"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(ErrorCode.FILE_TOO_LARGE.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.FILE_TOO_LARGE.getCode(), "文件超出大小限制"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "参数格式不正确"));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "缺少必要参数: " + ex.getParameterName()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "不支持的请求方法"));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(HandlerMethodValidationException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "参数校验失败"));
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMultipart(MultipartException ex) {
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.PARAM_INVALID.getCode(), "文件上传请求格式不正确"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(ErrorCode.NOT_FOUND.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.NOT_FOUND.getCode(), "资源不存在"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        // Spring Security 方法级鉴权拒绝（@PreAuthorize）也记录为真实越权拦截事件
        securityEventService.record(SecurityEventService.MODULE_APP, "ACCESS_DENIED",
                "AUTHZ_METHOD_DENIED", "HIGH", "BLOCK", "BLOCKED", null, null,
                "接口级权限校验拒绝访问（角色或对象权限不足）");
        return ResponseEntity.status(ErrorCode.FORBIDDEN.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.FORBIDDEN.getCode(), "无权限或越权访问"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknown(Exception ex) {
        log.error("未处理异常 requestId={}", RequestContext.getRequestId(), ex);
        return ResponseEntity.status(ErrorCode.INTERNAL.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.INTERNAL.getCode(), "系统内部错误"));
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }
}
