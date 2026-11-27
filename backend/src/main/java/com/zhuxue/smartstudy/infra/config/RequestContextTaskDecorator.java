package com.zhuxue.smartstudy.infra.config;

import com.zhuxue.smartstudy.common.request.RequestContext;
import org.springframework.core.task.TaskDecorator;

/**
 * 异步任务上下文装饰器：把提交线程的 request_id / ip / userId / role 传递到异步线程，
 * 避免 ai_audit_log 因 request_id 为空而落库失败（FIX-01）。
 */
public class RequestContextTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        String requestId = RequestContext.getRequestId();
        String ip = RequestContext.getIp();
        Long userId = RequestContext.getUserId();
        String role = RequestContext.getRole();
        return () -> {
            try {
                RequestContext.init(requestId, ip);
                RequestContext.setUser(userId, role);
                runnable.run();
            } finally {
                RequestContext.clear();
            }
        };
    }
}
