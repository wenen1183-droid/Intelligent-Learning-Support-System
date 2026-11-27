package com.zhuxue.smartstudy.ai.guard;

import java.util.ArrayList;
import java.util.List;

/**
 * 当前线程的 AI 安全检查轨迹收集器。
 * <p>
 * 由业务服务在调用模型前后开启，{@link AiInputGuard} / {@link AiGatewayImpl} / 业务校验
 * 把真实发生的检查结果写入轨迹，最后由业务服务按「场景 + 任务编号 + 题目序号」持久化。
 * 仅收集真实执行结果，不生成任何推测性的进度或统计。
 */
public final class AiSecurityTrace {

    /** 节点状态：与前端展示的七种状态一一对应（PENDING 由任务创建时预置） */
    public enum Status {
        PENDING("待检查"),
        PASS("通过"),
        MASKED("已脱敏"),
        BLOCKED("已拦截"),
        REVIEW("待人工复核"),
        FAILED("检查失败"),
        SKIPPED("未执行");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /**
     * 一次检查节点结果。
     *
     * @param itemSeq 任务内题目序号，0 表示任务级检查
     */
    public record Node(String nodeCode, String nodeName, Status status, String ruleCode,
                       String summary, Long eventId, int itemSeq) {
    }

    private static final ThreadLocal<AiSecurityTrace> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<AiSecurityTrace> PREVIOUS = new ThreadLocal<>();

    private final List<Node> nodes = new ArrayList<>();
    private final int defaultItemSeq;

    private AiSecurityTrace(int defaultItemSeq) {
        this.defaultItemSeq = defaultItemSeq;
    }

    /** 开启一层轨迹（支持嵌套：内层结束后恢复外层） */
    public static AiSecurityTrace open() {
        return open(0);
    }

    /** 开启一层轨迹，并指定默认题目序号 */
    public static AiSecurityTrace open(int itemSeq) {
        AiSecurityTrace trace = new AiSecurityTrace(itemSeq);
        PREVIOUS.set(CURRENT.get());
        CURRENT.set(trace);
        return trace;
    }

    /** 关闭当前层轨迹 */
    public static void close(AiSecurityTrace trace) {
        if (CURRENT.get() == trace) {
            AiSecurityTrace previous = PREVIOUS.get();
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
        PREVIOUS.remove();
    }

    /** 当前线程默认题目序号（无轨迹时为 0） */
    public static int currentItemSeq() {
        AiSecurityTrace trace = CURRENT.get();
        return trace == null ? 0 : trace.defaultItemSeq;
    }

    /** 记录一个检查节点到当前线程轨迹；没有开启轨迹时静默忽略 */
    public static void record(String nodeCode, String nodeName, Status status,
                              String ruleCode, String summary, Long eventId) {
        record(nodeCode, nodeName, status, ruleCode, summary, eventId, currentItemSeq());
    }

    public static void record(String nodeCode, String nodeName, Status status,
                              String ruleCode, String summary, Long eventId, int itemSeq) {
        AiSecurityTrace trace = CURRENT.get();
        if (trace == null) {
            return;
        }
        synchronized (trace.nodes) {
            trace.nodes.removeIf(node -> node.itemSeq() == itemSeq && node.nodeCode().equals(nodeCode));
            trace.nodes.add(new Node(nodeCode, nodeName, status, ruleCode, summary, eventId, itemSeq));
        }
    }

    public static void pass(String nodeCode, String nodeName) {
        pass(nodeCode, nodeName, "检查通过");
    }

    public static void pass(String nodeCode, String nodeName, String summary) {
        record(nodeCode, nodeName, Status.PASS, null, summary, null);
    }

    public static void masked(String nodeCode, String nodeName, String ruleCode, String summary) {
        record(nodeCode, nodeName, Status.MASKED, ruleCode, summary, null);
    }

    public static void blocked(String nodeCode, String nodeName, String ruleCode,
                               String summary, Long eventId) {
        record(nodeCode, nodeName, Status.BLOCKED, ruleCode, summary, eventId);
    }

    public static void review(String nodeCode, String nodeName, String ruleCode, String summary) {
        record(nodeCode, nodeName, Status.REVIEW, ruleCode, summary, null);
    }

    public static void failed(String nodeCode, String nodeName, String ruleCode,
                              String summary, Long eventId) {
        record(nodeCode, nodeName, Status.FAILED, ruleCode, summary, eventId);
    }

    /** 前置节点被拦截后，后续节点标记为未执行 */
    public static void skipped(String nodeCode, String nodeName) {
        record(nodeCode, nodeName, Status.SKIPPED, null, "前置检查未通过，本步骤未执行", null);
    }

    public List<Node> snapshot() {
        synchronized (nodes) {
            return List.copyOf(nodes);
        }
    }
}
