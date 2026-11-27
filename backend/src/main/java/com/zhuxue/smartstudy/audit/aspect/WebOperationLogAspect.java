package com.zhuxue.smartstudy.audit.aspect;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.audit.service.WebOperationLogService;
import com.zhuxue.smartstudy.common.error.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Web 操作日志切面：拦截 @WebOperation 方法，记录操作类型/模块/耗时/结果状态码。
 * 日志失败不阻断业务。
 */
@Aspect
@Component
public class WebOperationLogAspect {

    private static final ExpressionParser SPEL_PARSER = new SpelExpressionParser();

    private final WebOperationLogService operationLogService;

    public WebOperationLogAspect(WebOperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @Around("@annotation(webOperation)")
    public Object around(ProceedingJoinPoint joinPoint, WebOperation webOperation) throws Throwable {
        long start = System.currentTimeMillis();
        int statusCode = 200;
        try {
            return joinPoint.proceed();
        } catch (BusinessException e) {
            statusCode = e.getErrorCode().getHttpStatus().value();
            throw e;
        } catch (Throwable t) {
            statusCode = 500;
            throw t;
        } finally {
            try {
                HttpServletRequest request = currentRequest();
                operationLogService.record(
                        webOperation.type(),
                        webOperation.module(),
                        request != null ? request.getMethod() : null,
                        request != null ? request.getRequestURI() : null,
                        webOperation.targetType().isEmpty() ? null : webOperation.targetType(),
                        resolveTargetId(joinPoint, webOperation.targetId()),
                        statusCode,
                        (int) (System.currentTimeMillis() - start));
            } catch (Exception ignored) {
                // 日志装配失败不阻断业务
            }
        }
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private String resolveTargetId(ProceedingJoinPoint joinPoint, String spel) {
        if (spel == null || spel.isBlank()) {
            return null;
        }
        try {
            MethodSignature signature = (MethodSignature) joinPoint.getSignature();
            String[] paramNames = signature.getParameterNames();
            Object[] args = joinPoint.getArgs();
            StandardEvaluationContext context = new StandardEvaluationContext();
            for (int i = 0; i < paramNames.length; i++) {
                context.setVariable(paramNames[i], args[i]);
            }
            Object value = SPEL_PARSER.parseExpression(spel).getValue(context);
            return value == null ? null : String.valueOf(value);
        } catch (Exception e) {
            return null;
        }
    }
}
