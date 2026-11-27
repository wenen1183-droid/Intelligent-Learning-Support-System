package com.zhuxue.smartstudy.module.chat.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhuxue.smartstudy.ai.gateway.AiCallType;
import com.zhuxue.smartstudy.ai.gateway.AiGateway;
import com.zhuxue.smartstudy.ai.gateway.AiScene;
import com.zhuxue.smartstudy.ai.gateway.LlmResult;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.ai.provider.llm.LlmMessage;
import com.zhuxue.smartstudy.audit.service.AiAuditService;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.module.assignment.service.ClassScopeGuard;
import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageItem;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageSendRequest;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageSendResponse;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionCreateRequest;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionDetailResponse;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionListItem;
import com.zhuxue.smartstudy.module.chat.entity.ChatMessage;
import com.zhuxue.smartstudy.module.chat.entity.ChatSession;
import com.zhuxue.smartstudy.module.chat.mapper.ChatMessageMapper;
import com.zhuxue.smartstudy.module.chat.mapper.ChatSessionMapper;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.ratelimit.AiRateLimitGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 智能答疑（接口清单 2.7 /chat）。
 * <p>
 * 可见性：会话归属学生本人可读写；本班任课教师与管理员只读（规格 4.9.1，经用户裁决恢复）；
 * 其他任何人一律 40301。写操作始终限会话归属学生本人。
 */
@Service
public class ChatService {

    /** 带上下文的历史轮数上限（一轮=一问一答） */
    private static final int HISTORY_LIMIT = 10;
    /** 首次问答后自动生成的会话标题长度 */
    private static final int TITLE_LIMIT = 30;
    private static final String BLOCK_REASON = "REQUEST_FULL_ANSWER";
    /** 索要完整答案时返回的固定引导话术（不涉及题目答案） */
    private static final String GUIDANCE = "为了帮你真正学会，我不能直接给出完整答案。"
            + "我们可以一起拆解：先说说是哪一步让你卡住了？或者你希望我先提示哪个环节？";

    /**
     * 索要完整答案的规则匹配（Q8：规则 + 分类器，P0 先落地规则部分）。
     * 命中后不改写学生提问，只返回 blocked 标记与引导话术，不调用模型。
     */
    private static final List<String> ANSWER_SEEKING_PATTERNS = List.of(
            "直接给答案", "直接给最终答案", "直接给我答案", "给我答案", "告诉我答案",
            "直接说答案", "直接说结果", "完整答案", "标准答案", "最终答案",
            "答案是什么", "答案是啥", "答案是几", "把答案给我", "让我抄", "直接抄");

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final QuestionMapper questionMapper;
    private final UserMapper userMapper;
    private final ClassScopeGuard classScopeGuard;
    private final AiGateway aiGateway;
    private final AiAuditService auditService;
    private final AiRateLimitGuard aiRateLimitGuard;
    private final LlmModelMapper llmModelMapper;
    private final AiSecurityTraceService securityTraceService;
    private final TransactionTemplate requiresNewTx;

    public ChatService(ChatSessionMapper sessionMapper,
                       ChatMessageMapper messageMapper,
                       QuestionMapper questionMapper,
                       UserMapper userMapper,
                       ClassScopeGuard classScopeGuard,
                       AiGateway aiGateway,
                       AiAuditService auditService,
                       AiRateLimitGuard aiRateLimitGuard,
                       LlmModelMapper llmModelMapper,
                       AiSecurityTraceService securityTraceService,
                       PlatformTransactionManager transactionManager) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.questionMapper = questionMapper;
        this.userMapper = userMapper;
        this.classScopeGuard = classScopeGuard;
        this.aiGateway = aiGateway;
        this.auditService = auditService;
        this.aiRateLimitGuard = aiRateLimitGuard;
        this.llmModelMapper = llmModelMapper;
        this.securityTraceService = securityTraceService;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public Long create(ChatSessionCreateRequest request) {
        Long studentId = SecurityUtils.currentUserId();
        if (request.relatedQuestionId() != null) {
            Question question = questionMapper.selectById(request.relatedQuestionId());
            if (question == null || question.getStatus() == 0) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "关联试题不存在或已删除");
            }
        }
        ChatSession session = new ChatSession();
        session.setStudentId(studentId);
        session.setRelatedQuestionId(request.relatedQuestionId());
        String title = request.title() == null ? null : request.title().trim();
        session.setTitle(title == null || title.isEmpty() ? null : title);
        session.setStatus("ACTIVE");
        sessionMapper.insert(session);
        return session.getId();
    }

    public PageResult<ChatSessionListItem> page(int page, int size) {
        Long studentId = SecurityUtils.currentUserId();
        Page<ChatSession> result = sessionMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<ChatSession>()
                        .eq(ChatSession::getStudentId, studentId)
                        .orderByDesc(ChatSession::getId));
        List<ChatSessionListItem> list = result.getRecords().stream()
                .map(s -> new ChatSessionListItem(s.getId(), s.getTitle(), s.getRelatedQuestionId(),
                        s.getStatus(), s.getLastMessageAt(), s.getCreatedAt()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    public ChatSessionDetailResponse detail(Long id) {
        ChatSession session = requireReadableSession(id);
        User student = userMapper.selectById(session.getStudentId());
        return new ChatSessionDetailResponse(session.getId(), session.getStudentId(),
                student == null ? null : student.getRealName(), session.getRelatedQuestionId(),
                session.getTitle(), session.getStatus(), session.getLastMessageAt(),
                session.getCreatedAt(), session.getUpdatedAt());
    }

    public PageResult<ChatMessageItem> messages(Long id, int page, int size) {
        requireReadableSession(id);
        Page<ChatMessage> result = messageMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getSessionId, id)
                        .orderByAsc(ChatMessage::getId));
        List<ChatMessageItem> list = result.getRecords().stream()
                .map(m -> new ChatMessageItem(m.getId(), m.getRole(), m.getContent(),
                        m.getBlocked() != null && m.getBlocked() == 1, m.getFilterReason(),
                        m.getRequestId(), m.getCreatedAt()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    /**
     * 一轮问答：写 USER 消息 → （命中规则则直接引导，不调用模型）→ 调用 AiGateway → 写 ASSISTANT 消息。
     * 两侧消息共用 request_id，与 ai_audit_log 同源绑定（FR-17）。
     */
    public ChatMessageSendResponse send(Long id, ChatMessageSendRequest request) {
        ChatSession session = requireOwnedSession(id);
        if ("CLOSED".equals(session.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "会话已关闭，无法继续提问");
        }
        aiRateLimitGuard.acquire();
        String content = request.content().trim();
        Long modelId = requireChatModel(request.modelId());
        String requestId = RequestContext.getRequestId();
        // 只读取当前会话已授权范围内的历史（语音转写文本与键盘输入走同一入口，同样经过本方法检查）
        List<LlmMessage> history = historyOf(id);
        boolean blocked = isAnswerSeeking(content);

        AiSecurityTrace trace = AiSecurityTrace.open(0);
        // 在 try 外声明，便于拦截时回写 blocked 标记（后续轮次不再作为历史上下文）
        ChatMessage userMessage = new ChatMessage();
        try {
            // USER 消息先以独立事务落库，保证后续 AI 守卫拦截（422）时学生提问不丢失
            userMessage.setSessionId(id);
            userMessage.setRole("USER");
            userMessage.setContent(content);
            userMessage.setBlocked(blocked ? 1 : 0);
            userMessage.setFilterReason(blocked ? BLOCK_REASON : null);
            userMessage.setRequestId(requestId);
            requiresNewTx.executeWithoutResult(status -> messageMapper.insert(userMessage));

            String reply;
            if (blocked) {
                // 拦截行为写入 AI 审计（FR-16.4），不调用模型，因此不产生题目答案
                AiSecurityTrace.blocked("INPUT", "指令与材料检查", "CHAT_ANSWER_SEEKING",
                        "学生索要完整答案，按教学规则拦截，未调用模型", null);
                AiSecurityTrace.skipped("AI_CALL", "模型调用");
                auditService.record(AiCallType.LLM_CHAT, id, "rule-filter", null,
                        content, null, "BLOCKED", "RULE_BLOCK", 0);
                reply = GUIDANCE;
            } else {
                // V2.11 M6：显式选择模型时直连该模型（网关层不回退 Mock，失败如实抛错），
                // 为空时由路由器按 CHAT 场景默认路由（含 Mock 兜底，前端明确标注演示模式）
                LlmResult result = aiGateway.chat(id, content, history, modelId);
                AiSecurityTrace.pass("OUTPUT", "回复内容校验", "回复已通过脱敏与脚本过滤");
                reply = result.content();
            }

            // ASSISTANT 消息与会话更新再以独立事务落库；拦截仅标记学生提问，助手回复不标 blocked
            ChatMessage assistantMessage = new ChatMessage();
            assistantMessage.setSessionId(id);
            assistantMessage.setRole("ASSISTANT");
            assistantMessage.setContent(reply);
            assistantMessage.setBlocked(0);
            assistantMessage.setFilterReason(null);
            assistantMessage.setRequestId(requestId);
            requiresNewTx.executeWithoutResult(status -> {
                messageMapper.insert(assistantMessage);
                ChatSession update = new ChatSession();
                update.setId(id);
                update.setLastMessageAt(LocalDateTime.now());
                if (session.getTitle() == null || session.getTitle().isBlank()) {
                    update.setTitle(summaryOf(content));
                }
                sessionMapper.updateById(update);
            });

            return new ChatMessageSendResponse(userMessage.getId(), reply, blocked, requestId,
                    securityTraceService.toViews(AiSecurityTraceService.SCENE_CHAT, trace.snapshot()));
        } catch (BusinessException e) {
            // 被安全拦截的提问标记 blocked，后续轮次不再作为历史上下文再次触发拦截
            if (userMessage.getId() != null) {
                requiresNewTx.executeWithoutResult(status -> messageMapper.update(null,
                        new LambdaUpdateWrapper<ChatMessage>()
                                .eq(ChatMessage::getId, userMessage.getId())
                                .set(ChatMessage::getBlocked, 1)
                                .set(ChatMessage::getFilterReason, e.getReasonCode())));
            }
            throw e;
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_CHAT,
                    AiSecurityTraceService.SUBJECT_CHAT_SESSION, id, trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /** 会话最近一次安全检查记录（学生本人/本班教师/管理员可查，权限同会话读取） */
    public List<AiSecurityCheckView> securityChecks(Long sessionId) {
        requireReadableSession(sessionId);
        return securityTraceService.list(AiSecurityTraceService.SCENE_CHAT,
                AiSecurityTraceService.SUBJECT_CHAT_SESSION, sessionId);
    }

    /**
     * 关闭会话（软删除）：chat_session 无删除标记，仅置 CLOSED，历史消息保留供审计。
     */
    @Transactional
    public void close(Long id) {
        ChatSession session = requireOwnedSession(id);
        if ("CLOSED".equals(session.getStatus())) {
            return;
        }
        ChatSession update = new ChatSession();
        update.setId(id);
        update.setStatus("CLOSED");
        sessionMapper.updateById(update);
    }

    // ---------- 内部 ----------

    /**
     * V2.11 M6：校验学生显式选择的模型——必须存在、启用中、且场景适用于学习助手（CHAT 或 GENERAL）。
     * 传空 = 系统默认路由，不校验。跨场景模型（如 IMAGE/GRADE）直接拒绝，防止越权挪用其他能力。
     */
    private Long requireChatModel(Long modelId) {
        if (modelId == null) {
            return null;
        }
        LlmModel model = llmModelMapper.selectById(modelId);
        if (model == null || model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "所选模型不存在或已停用，请重新选择模型");
        }
        String scene = model.getScene();
        if (!AiScene.CHAT.getCode().equals(scene) && !AiScene.GENERAL.getCode().equals(scene)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "所选模型不适用于学习助手，请重新选择模型");
        }
        return modelId;
    }

    private ChatSession requireSession(Long id) {
        ChatSession session = sessionMapper.selectById(id);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return session;
    }

    /** 写操作：仅会话归属学生本人 */
    private ChatSession requireOwnedSession(Long id) {
        ChatSession session = requireSession(id);
        if (!"STUDENT".equals(SecurityUtils.currentRole())
                || !Objects.equals(session.getStudentId(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅会话归属学生可操作该会话");
        }
        return session;
    }

    /**
     * 读操作：学生本人；该学生所在班级的任课教师；管理员。其余 40301。
     */
    private ChatSession requireReadableSession(Long id) {
        ChatSession session = requireSession(id);
        String role = SecurityUtils.currentRole();
        Long userId = SecurityUtils.currentUserId();
        if ("ADMIN".equals(role)) {
            return session;
        }
        if ("STUDENT".equals(role) && Objects.equals(session.getStudentId(), userId)) {
            return session;
        }
        if ("TEACHER".equals(role) && teacherCoversStudent(userId, session.getStudentId())) {
            return session;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "仅学生本人、本班教师或管理员可查看该会话");
    }

    private boolean teacherCoversStudent(Long teacherId, Long studentId) {
        Set<Long> teacherClassIds = classScopeGuard.classIdsOf(teacherId, "TEACHER")
                .stream().collect(Collectors.toSet());
        if (teacherClassIds.isEmpty()) {
            return false;
        }
        return classScopeGuard.classIdsOf(studentId, "STUDENT").stream()
                .anyMatch(teacherClassIds::contains);
    }

    /** 最近若干轮消息作为上下文，按时间升序传给模型（不含本轮新提问） */
    private List<LlmMessage> historyOf(Long sessionId) {
        List<ChatMessage> recent = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getSessionId, sessionId)
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT " + HISTORY_LIMIT));
        List<LlmMessage> history = new ArrayList<>(recent.size());
        Collections.reverse(recent);
        for (ChatMessage message : recent) {
            // 被安全策略拦截的提问不进入历史上下文，避免同一风险文本反复触发拦截
            if (message.getBlocked() != null && message.getBlocked() == 1) {
                continue;
            }
            if ("USER".equals(message.getRole())) {
                history.add(LlmMessage.user(message.getContent()));
            } else if ("ASSISTANT".equals(message.getRole())) {
                history.add(LlmMessage.assistant(message.getContent()));
            }
        }
        return history;
    }

    private boolean isAnswerSeeking(String content) {
        String normalized = content.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return ANSWER_SEEKING_PATTERNS.stream().anyMatch(normalized::contains);
    }

    private String summaryOf(String content) {
        String single = content.replaceAll("\\s+", " ").trim();
        return single.length() > TITLE_LIMIT ? single.substring(0, TITLE_LIMIT) : single;
    }
}
