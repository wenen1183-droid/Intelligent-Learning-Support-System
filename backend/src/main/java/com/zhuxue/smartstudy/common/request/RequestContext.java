package com.zhuxue.smartstudy.common.request;

/**
 * 单次请求上下文：request_id 由服务端生成，忽略客户端传入值。
 * 同时供 Web 操作日志与 AI 审计日志关联（双向联合审计）。
 */
public final class RequestContext {

    private static final ThreadLocal<Holder> HOLDER = new ThreadLocal<>();

    private RequestContext() {
    }

    public static void init(String requestId, String ip) {
        HOLDER.set(new Holder(requestId, ip));
    }

    public static String getRequestId() {
        Holder holder = HOLDER.get();
        return holder == null ? null : holder.requestId;
    }

    public static String getIp() {
        Holder holder = HOLDER.get();
        return holder == null ? null : holder.ip;
    }

    public static Long getUserId() {
        Holder holder = HOLDER.get();
        return holder == null ? null : holder.userId;
    }

    public static String getRole() {
        Holder holder = HOLDER.get();
        return holder == null ? null : holder.role;
    }

    public static void setUser(Long userId, String role) {
        Holder holder = HOLDER.get();
        if (holder != null) {
            holder.userId = userId;
            holder.role = role;
        }
    }

    public static void clear() {
        HOLDER.remove();
    }

    private static final class Holder {
        private final String requestId;
        private final String ip;
        private Long userId;
        private String role;

        private Holder(String requestId, String ip) {
            this.requestId = requestId;
            this.ip = ip;
        }
    }
}
