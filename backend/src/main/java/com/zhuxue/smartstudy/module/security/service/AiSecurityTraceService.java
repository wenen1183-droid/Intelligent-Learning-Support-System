package com.zhuxue.smartstudy.module.security.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.request.RequestContext;
import com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView;
import com.zhuxue.smartstudy.module.security.entity.AiSecurityCheck;
import com.zhuxue.smartstudy.module.security.mapper.AiSecurityCheckMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 安全检查轨迹持久化与查询。
 * 所有节点来自 {@link AiSecurityTrace} 收集到的真实执行结果；
 * 持久化失败不影响业务主流程。
 */
@Service
public class AiSecurityTraceService {

    private static final Logger log = LoggerFactory.getLogger(AiSecurityTraceService.class);

    public static final String SCENE_QUESTION_GEN = "QUESTION_GEN";
    public static final String SCENE_GRADE = "GRADE";
    public static final String SCENE_KG_PLAN = "KG_PLAN";
    public static final String SCENE_KG_IMAGE = "KG_IMAGE";
    public static final String SCENE_CHAT = "CHAT";
    public static final String SCENE_DOCX_IMPORT = "DOCX_IMPORT";

    public static final String SUBJECT_AI_GENERATE_TASK = "AI_GENERATE_TASK";
    public static final String SUBJECT_GRADE_TASK = "GRADE_TASK";
    public static final String SUBJECT_KG_TASK = "KG_TASK";
    public static final String SUBJECT_CHAT_SESSION = "CHAT_SESSION";
    public static final String SUBJECT_QUESTION_IMPORT = "QUESTION_IMPORT";

    /** 检查节点定义（任务创建时预置为「待检查」） */
    public record NodeDef(String code, String name) {
    }

    private final AiSecurityCheckMapper mapper;

    public AiSecurityTraceService(AiSecurityCheckMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 任务创建时预置节点，让页面在检查开始前显示「待检查」而不是空白。
     */
    public void initNodes(String scene, String subjectType, Long subjectId,
                          int itemSeq, List<NodeDef> defs) {
        try {
            Long actorId = currentActorId();
            for (NodeDef def : defs) {
                if (find(scene, subjectType, subjectId, itemSeq, def.code()) != null) {
                    continue;
                }
                AiSecurityCheck entity = new AiSecurityCheck();
                entity.setScene(scene);
                entity.setSubjectType(subjectType);
                entity.setSubjectId(subjectId);
                entity.setItemSeq(itemSeq);
                entity.setNodeCode(def.code());
                entity.setNodeName(def.name());
                entity.setStatus(AiSecurityTrace.Status.PENDING.name());
                entity.setSummary("等待后端执行检查");
                entity.setActorId(actorId);
                mapper.insert(entity);
            }
        } catch (Exception e) {
            log.warn("安全检查节点初始化失败 scene={} subject={}/{} err={}",
                    scene, subjectType, subjectId, e.getMessage());
        }
    }

    /**
     * 保存一层轨迹中的全部节点（按 scene + 任务 + 题目序号 upsert）。
     */
    public void saveTrace(String scene, String subjectType, Long subjectId, List<AiSecurityTrace.Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return;
        }
        try {
            Long actorId = currentActorId();
            for (AiSecurityTrace.Node node : nodes) {
                AiSecurityCheck existing = find(scene, subjectType, subjectId,
                        node.itemSeq(), node.nodeCode());
                if (existing == null) {
                    AiSecurityCheck entity = new AiSecurityCheck();
                    entity.setScene(scene);
                    entity.setSubjectType(subjectType);
                    entity.setSubjectId(subjectId);
                    entity.setItemSeq(node.itemSeq());
                    entity.setNodeCode(node.nodeCode());
                    entity.setNodeName(node.nodeName());
                    entity.setStatus(node.status().name());
                    entity.setRuleCode(node.ruleCode());
                    entity.setSummary(truncate(node.summary(), 300));
                    entity.setEventId(node.eventId());
                    entity.setActorId(actorId);
                    mapper.insert(entity);
                } else {
                    AiSecurityCheck update = new AiSecurityCheck();
                    update.setId(existing.getId());
                    update.setNodeName(node.nodeName());
                    update.setStatus(node.status().name());
                    update.setRuleCode(node.ruleCode());
                    update.setSummary(truncate(node.summary(), 300));
                    update.setEventId(node.eventId());
                    update.setUpdatedAt(LocalDateTime.now());
                    mapper.updateById(update);
                }
            }
        } catch (Exception e) {
            log.warn("安全检查轨迹保存失败 scene={} subject={}/{} err={}",
                    scene, subjectType, subjectId, e.getMessage());
        }
    }

    /**
     * 重试前清理该题旧节点，避免旧的拦截/失败结论残留。
     */
    public void resetItem(String scene, String subjectType, Long subjectId, int itemSeq) {
        try {
            mapper.delete(new LambdaQueryWrapper<AiSecurityCheck>()
                    .eq(AiSecurityCheck::getScene, scene)
                    .eq(AiSecurityCheck::getSubjectType, subjectType)
                    .eq(AiSecurityCheck::getSubjectId, subjectId)
                    .eq(AiSecurityCheck::getItemSeq, itemSeq));
        } catch (Exception e) {
            log.warn("安全检查轨迹重置失败 scene={} subject={}/{} item={} err={}",
                    scene, subjectType, subjectId, itemSeq, e.getMessage());
        }
    }

    /** 任务全部检查节点（按题目序号、写入顺序） */
    public List<AiSecurityCheckView> list(String scene, String subjectType, Long subjectId) {
        return mapper.selectList(new LambdaQueryWrapper<AiSecurityCheck>()
                        .eq(AiSecurityCheck::getScene, scene)
                        .eq(AiSecurityCheck::getSubjectType, subjectType)
                        .eq(AiSecurityCheck::getSubjectId, subjectId)
                        .orderByAsc(AiSecurityCheck::getItemSeq)
                        .orderByAsc(AiSecurityCheck::getId))
                .stream()
                .map(this::toView)
                .toList();
    }

    /** 任务级检查节点（itemSeq=0） */
    public List<AiSecurityCheckView> listTaskLevel(String scene, String subjectType, Long subjectId) {
        return list(scene, subjectType, subjectId).stream()
                .filter(v -> v.itemSeq() != null && v.itemSeq() == 0)
                .toList();
    }

    /** 同步接口（一次性返回）直接使用内存轨迹转视图，不落库 */
    public List<AiSecurityCheckView> toViews(String scene, List<AiSecurityTrace.Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        return nodes.stream()
                .map(node -> {
                    AiSecurityCheckCatalog.Meta meta = AiSecurityCheckCatalog.resolve(scene,
                            node.nodeCode(), node.ruleCode(), node.status().name(), node.nodeName());
                    return new AiSecurityCheckView(null, scene, node.itemSeq(),
                            node.nodeCode(), node.nodeName(), meta.displayName(),
                            meta.category(), meta.categoryLabel(), meta.flowRecord(),
                            node.status().name(), node.status().getLabel(), node.ruleCode(),
                            node.summary(), node.eventId(), null);
                })
                .toList();
    }

    private AiSecurityCheck find(String scene, String subjectType, Long subjectId,
                                 int itemSeq, String nodeCode) {
        return mapper.selectOne(new LambdaQueryWrapper<AiSecurityCheck>()
                .eq(AiSecurityCheck::getScene, scene)
                .eq(AiSecurityCheck::getSubjectType, subjectType)
                .eq(AiSecurityCheck::getSubjectId, subjectId)
                .eq(AiSecurityCheck::getItemSeq, itemSeq)
                .eq(AiSecurityCheck::getNodeCode, nodeCode)
                .last("LIMIT 1"));
    }

    private AiSecurityCheckView toView(AiSecurityCheck entity) {
        AiSecurityTrace.Status status;
        try {
            status = AiSecurityTrace.Status.valueOf(entity.getStatus());
        } catch (Exception e) {
            status = AiSecurityTrace.Status.FAILED;
        }
        AiSecurityCheckCatalog.Meta meta = AiSecurityCheckCatalog.resolve(entity.getScene(),
                entity.getNodeCode(), entity.getRuleCode(), status.name(), entity.getNodeName());
        return new AiSecurityCheckView(entity.getId(), entity.getScene(), entity.getItemSeq(),
                entity.getNodeCode(), entity.getNodeName(), meta.displayName(),
                meta.category(), meta.categoryLabel(), meta.flowRecord(),
                status.name(), status.getLabel(), entity.getRuleCode(), entity.getSummary(),
                entity.getEventId(), entity.getUpdatedAt());
    }

    private Long currentActorId() {
        Long userId = SecurityUtils.currentUserId();
        return userId != null ? userId : RequestContext.getUserId();
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }
}
