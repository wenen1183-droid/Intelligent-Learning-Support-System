package com.zhuxue.smartstudy.module.knowledge.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeDetailResponse;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeNode;
import com.zhuxue.smartstudy.module.knowledge.dto.KnowledgeSaveRequest;
import com.zhuxue.smartstudy.module.knowledge.dto.PrerequisitesRequest;
import com.zhuxue.smartstudy.module.knowledge.entity.Knowledge;
import com.zhuxue.smartstudy.module.knowledge.entity.KnowledgePrerequisite;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgePrerequisiteMapper;
import com.zhuxue.smartstudy.module.question.entity.QuestionKnowledge;
import com.zhuxue.smartstudy.module.question.mapper.QuestionKnowledgeMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识点管理（接口清单 2.3）。层级 1 学科 / 2 章 / 3 节 / 4 知识点。
 */
@Service
public class KnowledgeService {

    private final KnowledgeMapper knowledgeMapper;
    private final KnowledgePrerequisiteMapper prerequisiteMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;

    public KnowledgeService(KnowledgeMapper knowledgeMapper,
                            KnowledgePrerequisiteMapper prerequisiteMapper,
                            QuestionKnowledgeMapper questionKnowledgeMapper) {
        this.knowledgeMapper = knowledgeMapper;
        this.prerequisiteMapper = prerequisiteMapper;
        this.questionKnowledgeMapper = questionKnowledgeMapper;
    }

    /**
     * 构建知识点树。parent_id 为空的节点作为根，递归组装。
     */
    public List<KnowledgeNode> tree(String subject, String textbookVersion) {
        LambdaQueryWrapper<Knowledge> wrapper = new LambdaQueryWrapper<Knowledge>()
                .eq(Knowledge::getStatus, 1);
        if (subject != null && !subject.isBlank()) {
            wrapper.eq(Knowledge::getSubject, subject.trim());
        }
        if (textbookVersion != null && !textbookVersion.isBlank()) {
            wrapper.eq(Knowledge::getTextbookVersion, textbookVersion.trim());
        }
        wrapper.orderByAsc(Knowledge::getSortNo).orderByAsc(Knowledge::getId);

        List<Knowledge> all = knowledgeMapper.selectList(wrapper);
        Map<Long, List<Knowledge>> childrenByParent = new HashMap<>();
        List<Knowledge> roots = new ArrayList<>();
        Set<Long> ids = all.stream().map(Knowledge::getId).collect(Collectors.toSet());
        for (Knowledge k : all) {
            if (k.getParentId() == null || !ids.contains(k.getParentId())) {
                roots.add(k);
            } else {
                childrenByParent.computeIfAbsent(k.getParentId(), key -> new ArrayList<>()).add(k);
            }
        }
        return roots.stream()
                .map(root -> buildNode(root, childrenByParent, new HashSet<>()))
                .toList();
    }

    public KnowledgeDetailResponse detail(Long id) {
        Knowledge knowledge = requireKnowledge(id);
        Knowledge parent = knowledge.getParentId() == null ? null : knowledgeMapper.selectById(knowledge.getParentId());

        List<Long> prerequisiteIds = prerequisiteMapper
                .selectList(new LambdaQueryWrapper<KnowledgePrerequisite>()
                        .eq(KnowledgePrerequisite::getKnowledgeId, id))
                .stream()
                .map(KnowledgePrerequisite::getPrerequisiteId)
                .toList();

        List<KnowledgeDetailResponse.Brief> prerequisites = prerequisiteIds.isEmpty()
                ? List.of()
                : knowledgeMapper.selectBatchIds(prerequisiteIds).stream()
                        .map(p -> new KnowledgeDetailResponse.Brief(p.getId(), p.getName(), p.getLevel()))
                        .toList();

        return new KnowledgeDetailResponse(knowledge.getId(),
                knowledge.getParentId(),
                parent == null ? null : parent.getName(),
                knowledge.getSubject(),
                knowledge.getName(),
                knowledge.getLevel(),
                knowledge.getTextbookVersion(),
                knowledge.getCoreContent(),
                knowledge.getSortNo(),
                knowledge.getStatus(),
                prerequisites);
    }

    @Transactional
    public Long create(KnowledgeSaveRequest request) {
        validateParent(request.parentId(), request.subject(), request.level());
        Knowledge entity = new Knowledge();
        apply(entity, request);
        entity.setStatus(1);
        entity.setCreatedBy(SecurityUtils.currentUserId());
        knowledgeMapper.insert(entity);
        return entity.getId();
    }

    @Transactional
    public void update(Long id, KnowledgeSaveRequest request) {
        requireKnowledge(id);
        validateParent(request.parentId(), request.subject(), request.level());
        if (request.parentId() != null) {
            ensureNoCycle(id, request.parentId());
        }
        Knowledge entity = new Knowledge();
        entity.setId(id);
        apply(entity, request);
        knowledgeMapper.updateById(entity);
    }

    /**
     * 软删除：被题目引用、存在子节点或作为他人前置知识点时不允许删除（42201）。
     */
    @Transactional
    public void delete(Long id) {
        requireKnowledge(id);

        long childCount = knowledgeMapper.selectCount(new LambdaQueryWrapper<Knowledge>()
                .eq(Knowledge::getParentId, id)
                .eq(Knowledge::getStatus, 1));
        if (childCount > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "存在下级知识点，无法删除");
        }
        long questionRefs = questionKnowledgeMapper.selectCount(new LambdaQueryWrapper<QuestionKnowledge>()
                .eq(QuestionKnowledge::getKnowledgeId, id));
        if (questionRefs > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "知识点已被试题引用，无法删除");
        }
        long prerequisiteRefs = prerequisiteMapper.selectCount(new LambdaQueryWrapper<KnowledgePrerequisite>()
                .eq(KnowledgePrerequisite::getPrerequisiteId, id));
        if (prerequisiteRefs > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "知识点被其他知识点设为前置，无法删除");
        }

        prerequisiteMapper.delete(new LambdaQueryWrapper<KnowledgePrerequisite>()
                .eq(KnowledgePrerequisite::getKnowledgeId, id));

        Knowledge update = new Knowledge();
        update.setId(id);
        update.setStatus(0);
        knowledgeMapper.updateById(update);
    }

    /**
     * 全量覆盖前置关系，并校验环路（规格：前置关系防环由应用层校验）。
     */
    @Transactional
    public void updatePrerequisites(Long id, PrerequisitesRequest request) {
        requireKnowledge(id);

        Set<Long> targets = new LinkedHashSet<>();
        for (Long prerequisiteId : request.prerequisiteIds()) {
            if (prerequisiteId == null) {
                continue;
            }
            if (prerequisiteId.equals(id)) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "知识点不能以自身为前置");
            }
            targets.add(prerequisiteId);
        }
        if (!targets.isEmpty()) {
            long exists = knowledgeMapper.selectCount(new LambdaQueryWrapper<Knowledge>()
                    .in(Knowledge::getId, targets)
                    .eq(Knowledge::getStatus, 1));
            if (exists != targets.size()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "前置知识点不存在或已停用");
            }
        }

        Map<Long, Set<Long>> edges = loadEdges();
        edges.put(id, targets);
        Deque<Long> stack = new ArrayDeque<>(targets);
        Set<Long> visited = new HashSet<>();
        while (!stack.isEmpty()) {
            Long current = stack.pop();
            if (current.equals(id)) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "前置关系存在环路");
            }
            if (!visited.add(current)) {
                continue;
            }
            stack.addAll(edges.getOrDefault(current, Set.of()));
        }

        prerequisiteMapper.delete(new LambdaQueryWrapper<KnowledgePrerequisite>()
                .eq(KnowledgePrerequisite::getKnowledgeId, id));
        for (Long prerequisiteId : targets) {
            KnowledgePrerequisite entity = new KnowledgePrerequisite();
            entity.setKnowledgeId(id);
            entity.setPrerequisiteId(prerequisiteId);
            prerequisiteMapper.insert(entity);
        }
    }

    private KnowledgeNode buildNode(Knowledge knowledge, Map<Long, List<Knowledge>> childrenByParent, Set<Long> visited) {
        if (!visited.add(knowledge.getId())) {
            return new KnowledgeNode(knowledge.getId(), knowledge.getName(), knowledge.getLevel(),
                    knowledge.getSortNo(), knowledge.getTextbookVersion(), List.of());
        }
        List<KnowledgeNode> children = childrenByParent.getOrDefault(knowledge.getId(), List.of()).stream()
                .map(child -> buildNode(child, childrenByParent, visited))
                .toList();
        return new KnowledgeNode(knowledge.getId(), knowledge.getName(), knowledge.getLevel(),
                knowledge.getSortNo(), knowledge.getTextbookVersion(), children);
    }

    private void apply(Knowledge entity, KnowledgeSaveRequest request) {
        entity.setParentId(request.parentId());
        entity.setSubject(request.subject().trim());
        entity.setName(request.name().trim());
        entity.setLevel(request.level());
        entity.setTextbookVersion(request.textbookVersion());
        entity.setCoreContent(request.coreContent());
        entity.setSortNo(request.sortNo() == null ? 0 : request.sortNo());
    }

    private void validateParent(Long parentId, String subject, Integer level) {
        if (parentId == null) {
            return;
        }
        Knowledge parent = knowledgeMapper.selectById(parentId);
        if (parent == null || parent.getStatus() == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "上级知识点不存在或已停用");
        }
        if (!parent.getSubject().equals(subject)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "上级知识点学科不一致");
        }
        if (parent.getLevel() != level - 1) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "层级不合法：上级层级必须为当前层级减一");
        }
    }

    /**
     * 修改上级时校验父链中不包含自身，防止父子成环。
     */
    private void ensureNoCycle(Long id, Long parentId) {
        Long cursor = parentId;
        Set<Long> visited = new HashSet<>();
        while (cursor != null) {
            if (cursor.equals(id)) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "上级知识点不能是自身或其下级");
            }
            if (!visited.add(cursor)) {
                return;
            }
            Knowledge parent = knowledgeMapper.selectById(cursor);
            cursor = parent == null ? null : parent.getParentId();
        }
    }

    private Map<Long, Set<Long>> loadEdges() {
        Map<Long, Set<Long>> edges = new HashMap<>();
        for (KnowledgePrerequisite edge : prerequisiteMapper.selectList(null)) {
            edges.computeIfAbsent(edge.getKnowledgeId(), key -> new HashSet<>())
                    .add(edge.getPrerequisiteId());
        }
        return edges;
    }

    private Knowledge requireKnowledge(Long id) {
        Knowledge knowledge = knowledgeMapper.selectById(id);
        if (knowledge == null || knowledge.getStatus() == null || knowledge.getStatus() == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识点不存在");
        }
        return knowledge;
    }
}
