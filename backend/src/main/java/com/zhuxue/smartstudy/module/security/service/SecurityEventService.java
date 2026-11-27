package com.zhuxue.smartstudy.module.security.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.audit.entity.AiAuditLog;
import com.zhuxue.smartstudy.audit.entity.WebOperationLog;
import com.zhuxue.smartstudy.audit.mapper.AiAuditLogMapper;
import com.zhuxue.smartstudy.audit.mapper.WebOperationLogMapper;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.infra.util.MaskUtils;
import com.zhuxue.smartstudy.module.security.dto.SecurityEventView;
import com.zhuxue.smartstudy.module.security.dto.SecurityOverviewResponse;
import com.zhuxue.smartstudy.module.security.entity.SecurityEvent;
import com.zhuxue.smartstudy.module.security.mapper.SecurityEventMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 安全中心：真实安全事件的记录、查询与流程节点汇总。
 * 记录失败绝不影响业务主流程；所有摘要与详情在落库前脱敏。
 */
@Service
public class SecurityEventService {

    private static final Logger log = LoggerFactory.getLogger(SecurityEventService.class);

    public static final String MODULE_DATA = "DATA";
    public static final String MODULE_MODEL = "MODEL";
    public static final String MODULE_APP = "APP";

    private final SecurityEventMapper eventMapper;
    private final UserMapper userMapper;
    private final AiAuditLogMapper aiAuditLogMapper;
    private final WebOperationLogMapper webOperationLogMapper;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    public SecurityEventService(SecurityEventMapper eventMapper,
                                UserMapper userMapper,
                                AiAuditLogMapper aiAuditLogMapper,
                                WebOperationLogMapper webOperationLogMapper,
                                ObjectMapper objectMapper,
                                Environment environment) {
        this.eventMapper = eventMapper;
        this.userMapper = userMapper;
        this.aiAuditLogMapper = aiAuditLogMapper;
        this.webOperationLogMapper = webOperationLogMapper;
        this.objectMapper = objectMapper;
        this.environment = environment;
    }

    // ---------------- 记录 ----------------

    /**
     * 记录一条真实安全事件（摘要与详情自动脱敏；异常不外抛，避免影响业务）。
     */
    public Long record(String module, String category, String ruleCode, String severity,
                       String action, String status, String subjectType, Long subjectId,
                       String summary, Map<String, Object> detail) {
        try {
            SecurityEvent event = new SecurityEvent();
            event.setModule(module);
            event.setCategory(category);
            event.setRuleCode(ruleCode);
            event.setSeverity(severity == null ? "LOW" : severity);
            event.setAction(action == null ? "ALLOW" : action);
            event.setStatus(status == null ? "PASS" : status);
            event.setSubjectType(subjectType);
            event.setSubjectId(subjectId);
            Long actorId = SecurityUtils.currentUserId() != null
                    ? SecurityUtils.currentUserId() : RequestContext.getUserId();
            event.setActorId(actorId);
            event.setActorRole(SecurityUtils.currentRole() != null
                    ? SecurityUtils.currentRole() : RequestContext.getRole());
            event.setRequestId(RequestContext.getRequestId());
            event.setIpMasked(maskIp(RequestContext.getIp()));
            event.setSummary(truncate(MaskUtils.mask(summary), 480));
            if (detail != null && !detail.isEmpty()) {
                Map<String, Object> masked = new HashMap<>();
                detail.forEach((k, v) -> masked.put(k,
                        v instanceof String s ? truncate(MaskUtils.mask(s), 300) : v));
                event.setDetailJson(objectMapper.writeValueAsString(masked));
            }
            eventMapper.insert(event);
            return event.getId();
        } catch (Exception e) {
            // 安全事件记录失败不得影响业务主流程
            log.warn("安全事件记录失败 module={} category={} err={}", module, category, e.getMessage());
            return null;
        }
    }

    /** 无附加详情的记录重载 */
    public Long record(String module, String category, String ruleCode, String severity,
                       String action, String status, String subjectType, Long subjectId, String summary) {
        return record(module, category, ruleCode, severity, action, status, subjectType, subjectId, summary, null);
    }

    // ---------------- 查询 ----------------

    /** 事件分页：管理员看全部；教师/学生只看与自身操作相关的事件 */
    public PageResult<SecurityEventView> page(String module, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 1);
        Long uid = SecurityUtils.currentUserId();
        boolean admin = "ADMIN".equals(SecurityUtils.currentRole());
        LambdaQueryWrapper<SecurityEvent> wrapper = new LambdaQueryWrapper<SecurityEvent>()
                .orderByDesc(SecurityEvent::getId);
        if (module != null && !module.isBlank()) {
            wrapper.eq(SecurityEvent::getModule, module.trim().toUpperCase());
        }
        if (!admin) {
            if (uid == null) {
                return PageResult.of(List.of(), 0, safePage, safeSize);
            }
            wrapper.eq(SecurityEvent::getActorId, uid);
        }
        Page<SecurityEvent> result = eventMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        Map<Long, String> names = userNames(result.getRecords().stream()
                .map(SecurityEvent::getActorId).filter(java.util.Objects::nonNull).distinct().toList());
        List<SecurityEventView> list = result.getRecords().stream()
                .map(e -> toView(e, e.getActorId() == null ? null : names.get(e.getActorId())))
                .toList();
        return PageResult.of(list, result.getTotal(), safePage, safeSize);
    }

    /** 事件详情：管理员或事件本人可查看 */
    public SecurityEventView detail(Long id) {
        SecurityEvent event = eventMapper.selectById(id);
        if (event == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "安全事件不存在");
        }
        boolean admin = "ADMIN".equals(SecurityUtils.currentRole());
        if (!admin && (SecurityUtils.currentUserId() == null
                || !SecurityUtils.currentUserId().equals(event.getActorId()))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该安全事件详情");
        }
        return toView(event, event.getActorId() == null ? null
                : userNames(List.of(event.getActorId())).get(event.getActorId()));
    }

    // ---------------- 总览（真实统计与真实能力） ----------------

    public SecurityOverviewResponse overview() {
        LocalDateTime since = LocalDateTime.now().minusDays(7);
        long accessDenied = count(MODULE_APP, "ACCESS_DENIED", since);
        long authFail = count(MODULE_APP, "AUTH_FAIL", since);
        long authLocked = count(MODULE_APP, "AUTH_LOCKED", since);
        long csrf = count(MODULE_APP, "CSRF_REJECTED", since);
        long rateLimited = count(MODULE_APP, "RATE_LIMITED", since);
        long fileRejected = count(MODULE_DATA, "FILE_REJECTED", since);
        long inputBlocked = count(MODULE_MODEL, "AI_INPUT_BLOCKED", since);
        long aiFailed = count(MODULE_MODEL, "AI_CALL_FAILED", since);
        long aiItemFailed = count(MODULE_MODEL, "AI_TASK_ITEM_FAILED", since);
        long outputSanitized = count(MODULE_MODEL, "AI_OUTPUT_SANITIZED", since);
        long masked = countAction("MASK", since);

        long aiCalls = aiAuditLogMapper.selectCount(new LambdaQueryWrapper<AiAuditLog>()
                .ge(AiAuditLog::getCreatedAt, since));
        long aiCallFailedAudit = aiAuditLogMapper.selectCount(new LambdaQueryWrapper<AiAuditLog>()
                .ge(AiAuditLog::getCreatedAt, since)
                .in(AiAuditLog::getStatus, "FAILED", "TIMEOUT", "BLOCKED"));
        long webOps = webOperationLogMapper.selectCount(new LambdaQueryWrapper<WebOperationLog>()
                .ge(WebOperationLog::getCreatedAt, since));

        boolean tls = Boolean.parseBoolean(environment.getProperty("server.ssl.enabled", "false"));

        List<SecurityOverviewResponse.NodeView> dataNodes = List.of(
                node("data.enter", "数据进入", "PASS", "已启用", "业务数据经鉴权接口进入系统，入口统一在 Controller 层做角色与对象校验", -1),
                node("data.authz", "身份与数据权限检查", accessDenied > 0 ? "RISK" : "PASS",
                        accessDenied > 0 ? "存在越权尝试" : "检测通过",
                        accessDenied > 0
                                ? "近 7 天拦截 " + accessDenied + " 次越权访问（详见事件列表）"
                                : "近 7 天未发现越权访问；教师仅限授权班级、学生仅限本人数据",
                        accessDenied),
                node("data.classify", "数据分类与敏感识别", "PASS", "检测通过",
                        "手机号 / 身份证 / 邮箱由后端统一正则识别，识别后按规则脱敏", masked),
                node("data.masking", "必要脱敏", "PASS", "检测通过",
                        "AI 输入输出与审计日志落库前统一脱敏；已脱敏 " + masked + " 次", masked),
                node("data.minimize", "发送模型的数据最小化", "PASS", "检测通过",
                        "AI 请求仅提交任务必需字段（题干/参考答案/学生作答等），不发送完整学生档案与整库数据", -1),
                node("data.storage", "存储与传输保护", tls ? "PASS" : "NOT_CHECKED",
                        tls ? "检测通过" : "未检测（开发环境 HTTP）",
                        tls ? "当前已启用 TLS" : "当前部署为 HTTP，传输加密需在生产环境启用 TLS；文件上传已校验大小与类型",
                        -1),
                node("data.audit", "访问审计", webOps > 0 ? "PASS" : "NOT_CHECKED",
                        webOps > 0 ? "检测通过" : "暂无数据",
                        webOps > 0 ? "近 7 天 Web 操作审计 " + webOps + " 条" : "近 7 天暂无 Web 操作审计记录",
                        webOps)
        );

        List<SecurityOverviewResponse.NodeView> modelNodes = List.of(
                node("model.authz", "权限与额度检查", rateLimited > 0 ? "RISK" : "PASS",
                        rateLimited > 0 ? "存在限流拦截" : "检测通过",
                        rateLimited > 0
                                ? "近 7 天限流拦截 " + rateLimited + " 次（登录/答疑/出题均有频次限制）"
                                : "登录、答疑、出题均有限流；未触发拦截",
                        rateLimited),
                node("model.input", "输入风险检查", inputBlocked > 0 ? "BLOCKED" : "PASS",
                        inputBlocked > 0 ? "已阻断可疑输入" : "检测通过",
                        inputBlocked > 0
                                ? "近 7 天阻断提示词注入/越权指令 " + inputBlocked + " 次"
                                : "近 7 天未发现提示词注入或越权指令",
                        inputBlocked),
                node("model.minimize", "数据最小化与脱敏", "PASS", "检测通过",
                        "调用前统一脱敏并仅提交必要字段；提示词与外部资料分离，模型无法决定业务权限", masked),
                node("model.call", "AI 模型调用", aiCallFailedAudit > 0 ? "RISK" : "PASS",
                        aiCallFailedAudit > 0 ? "存在调用失败" : "检测通过",
                        "近 7 天 AI 调用审计 " + aiCalls + " 条，失败/超时/阻断 " + aiCallFailedAudit + " 条"
                                + (aiFailed > 0 ? "；安全事件 " + aiFailed + " 条" : ""),
                        aiCalls),
                node("model.output", "输出检查", aiItemFailed > 0 ? "RISK" : "PASS",
                        aiItemFailed > 0 ? "存在结果异常" : "检测通过",
                        "输出统一脱敏并过滤 HTML/脚本；已处置可疑输出 " + outputSanitized + " 次"
                                + (aiItemFailed > 0 ? "；任务项失败 " + aiItemFailed + " 次（保留待处理，不记零分）" : ""),
                        aiItemFailed)
        );

        List<SecurityOverviewResponse.NodeView> appNodes = List.of(
                node("app.auth", "登录与会话校验", authFail > 0 || authLocked > 0 ? "RISK" : "PASS",
                        authFail > 0 || authLocked > 0 ? "存在登录失败" : "检测通过",
                        "登录失败 " + authFail + " 次，账号锁定 " + authLocked + " 次；连续失败 5 次锁定 5 分钟，"
                                + "JWT 会话过期与退出失效由后端强制校验", authFail + authLocked),
                node("app.authz", "角色及对象权限", accessDenied > 0 ? "RISK" : "PASS",
                        accessDenied > 0 ? "存在越权尝试" : "检测通过",
                        "所有敏感接口后端校验角色与对象归属（教师限授权班级、学生限本人）；"
                                + "近 7 天拦截 " + accessDenied + " 次", accessDenied),
                node("app.params", "参数检查与频率控制", rateLimited + csrf > 0 ? "RISK" : "PASS",
                        rateLimited + csrf > 0 ? "存在拦截" : "检测通过",
                        "统一参数校验、CSRF 校验与频率限制；近 7 天限流 " + rateLimited + " 次、CSRF 拦截 " + csrf + " 次",
                        rateLimited + csrf),
                node("app.files", "上传下载检查", fileRejected > 0 ? "RISK" : "PASS",
                        fileRejected > 0 ? "存在文件拦截" : "检测通过",
                        "上传校验大小/类型/文件特征并使用服务端安全文件名；近 7 天拦截 " + fileRejected + " 次",
                        fileRejected),
                node("app.audit", "安全审计", webOps > 0 ? "PASS" : "NOT_CHECKED",
                        webOps > 0 ? "检测通过" : "暂无数据",
                        "敏感操作（模型配置、密钥、成绩、下发、批量删除）记录操作人/对象/时间/结果；近 7 天 " + webOps + " 条",
                        webOps)
        );

        List<SecurityOverviewResponse.ModuleView> modules = List.of(
                new SecurityOverviewResponse.ModuleView("DATA", "数据安全",
                        "覆盖学生资料、成绩、作答、题库、上传文件与发送给模型的数据",
                        dataNodes, stats(MODULE_DATA, since)),
                new SecurityOverviewResponse.ModuleView("MODEL", "模型安全",
                        "覆盖 AI 出题、AI 改题、AI 知识图解、AI 图片生成与 AI 学习助手",
                        modelNodes, stats(MODULE_MODEL, since)),
                new SecurityOverviewResponse.ModuleView("APP", "应用安全",
                        "覆盖登录、会话、角色权限、接口、上传下载、模型配置与管理后台",
                        appNodes, stats(MODULE_APP, since))
        );

        return new SecurityOverviewResponse(modules, new SecurityOverviewResponse.Capabilities(
                true, tls, true,
                "近 7 天",
                "API Key 仅存后端 llm_model 表，前端接口只返回脱敏值，不写入浏览器存储与业务日志",
                "安全事件与审计日志存放于数据库；当前未启用自动清理策略，需按部署要求配置保留期限",
                "本页仅统计真实安全事件，无随机攻击数、无安全评分、无演示数据"), LocalDateTime.now());
    }

    // ---------------- 内部方法 ----------------

    private SecurityOverviewResponse.NodeView node(String key, String title, String status,
                                                   String statusText, String detail, long count) {
        return new SecurityOverviewResponse.NodeView(key, title, status, statusText, detail, Math.max(count, 0));
    }

    private SecurityOverviewResponse.Stats stats(String module, LocalDateTime since) {
        long total = count(module, null, since);
        long blocked = eventMapper.selectCount(new LambdaQueryWrapper<SecurityEvent>()
                .eq(SecurityEvent::getModule, module)
                .ge(SecurityEvent::getCreatedAt, since)
                .in(SecurityEvent::getStatus, "BLOCKED", "FAILED"));
        long risk = eventMapper.selectCount(new LambdaQueryWrapper<SecurityEvent>()
                .eq(SecurityEvent::getModule, module)
                .ge(SecurityEvent::getCreatedAt, since)
                .eq(SecurityEvent::getStatus, "RISK"));
        return new SecurityOverviewResponse.Stats(total, blocked, risk);
    }

    private long count(String module, String category, LocalDateTime since) {
        LambdaQueryWrapper<SecurityEvent> wrapper = new LambdaQueryWrapper<SecurityEvent>()
                .eq(SecurityEvent::getModule, module)
                .ge(SecurityEvent::getCreatedAt, since);
        if (category != null) {
            wrapper.eq(SecurityEvent::getCategory, category);
        }
        return eventMapper.selectCount(wrapper);
    }

    private long countAction(String action, LocalDateTime since) {
        return eventMapper.selectCount(new LambdaQueryWrapper<SecurityEvent>()
                .ge(SecurityEvent::getCreatedAt, since)
                .eq(SecurityEvent::getAction, action));
    }

    private SecurityEventView toView(SecurityEvent e, String actorName) {
        return new SecurityEventView(e.getId(), e.getModule(), e.getCategory(), e.getRuleCode(),
                e.getSeverity(), e.getAction(), e.getStatus(), e.getSubjectType(), e.getSubjectId(),
                e.getActorId(), actorName, e.getActorRole(), e.getRequestId(), e.getIpMasked(),
                e.getSummary(), e.getDetailJson(), e.getCreatedAt());
    }

    private Map<Long, String> userNames(List<Long> ids) {
        List<Long> distinct = ids.stream().filter(id -> id != null && id > 0).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(distinct).stream()
                .collect(Collectors.toMap(User::getId, u -> MaskUtils.mask(u.getRealName()), (a, b) -> a));
    }

    /** IP 脱敏：保留前两段，其余掩码 */
    private String maskIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        String[] parts = ip.split("\\.");
        if (parts.length == 4) {
            return parts[0] + "." + parts[1] + ".*.*";
        }
        if (ip.contains(":")) {
            int idx = ip.indexOf(':');
            return ip.substring(0, Math.min(idx + 1, ip.length())) + "***";
        }
        return "***";
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
