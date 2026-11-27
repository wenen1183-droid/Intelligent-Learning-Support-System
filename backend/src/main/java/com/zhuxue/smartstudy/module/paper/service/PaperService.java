package com.zhuxue.smartstudy.module.paper.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.assignment.entity.Assignment;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentMapper;
import com.zhuxue.smartstudy.module.paper.dto.PaperDetailResponse;
import com.zhuxue.smartstudy.module.paper.dto.PaperListItem;
import com.zhuxue.smartstudy.module.paper.dto.PaperPreviewResponse;
import com.zhuxue.smartstudy.module.paper.dto.PaperQuestionItem;
import com.zhuxue.smartstudy.module.paper.dto.PaperQuestionsUpdateRequest;
import com.zhuxue.smartstudy.module.paper.dto.PaperSaveRequest;
import com.zhuxue.smartstudy.module.paper.entity.Paper;
import com.zhuxue.smartstudy.module.paper.entity.PaperQuestion;
import com.zhuxue.smartstudy.module.paper.mapper.PaperMapper;
import com.zhuxue.smartstudy.module.paper.mapper.PaperQuestionMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 试卷组卷（接口清单 2.5）。
 * 详情/修改/删除/组卷/预览均限定试卷创建者本人（T*）；列表对全体教师可见（T）。
 */
@Service
public class PaperService {

    private static final BigDecimal MAX_TOTAL_SCORE = new BigDecimal("9999.99");

    private final PaperMapper paperMapper;
    private final PaperQuestionMapper paperQuestionMapper;
    private final QuestionMapper questionMapper;
    private final AssignmentMapper assignmentMapper;

    public PaperService(PaperMapper paperMapper,
                        PaperQuestionMapper paperQuestionMapper,
                        QuestionMapper questionMapper,
                        AssignmentMapper assignmentMapper) {
        this.paperMapper = paperMapper;
        this.paperQuestionMapper = paperQuestionMapper;
        this.questionMapper = questionMapper;
        this.assignmentMapper = assignmentMapper;
    }

    public PageResult<PaperListItem> page(int page, int size, String subject, String status, String keyword) {
        LambdaQueryWrapper<Paper> wrapper = new LambdaQueryWrapper<>();
        if (subject != null && !subject.isBlank()) {
            wrapper.eq(Paper::getSubject, subject.trim());
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(Paper::getStatus, status.trim());
        } else {
            // 默认列表不含已归档试卷
            wrapper.ne(Paper::getStatus, "ARCHIVED");
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(Paper::getName, keyword.trim());
        }
        wrapper.orderByDesc(Paper::getId);

        Page<Paper> result = paperMapper.selectPage(new Page<>(page, size), wrapper);
        List<Paper> papers = result.getRecords();
        Map<Long, Long> counts = questionCounts(papers.stream().map(Paper::getId).toList());
        List<PaperListItem> list = papers.stream()
                .map(p -> new PaperListItem(p.getId(), p.getName(), p.getSubject(), p.getTotalScore(),
                        p.getStatus(), counts.getOrDefault(p.getId(), 0L), p.getCreatedBy(), p.getCreatedAt()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    public PaperDetailResponse detail(Long id) {
        Paper paper = requireOwnedPaper(id);
        return new PaperDetailResponse(paper.getId(), paper.getName(), paper.getSubject(), paper.getTotalScore(),
                paper.getStatus(), paper.getCreatedBy(), paper.getCreatedAt(), paper.getUpdatedAt(),
                itemsOf(id));
    }

    @Transactional
    public Long create(PaperSaveRequest request) {
        Paper paper = new Paper();
        paper.setName(request.name().trim());
        paper.setSubject(request.subject().trim());
        paper.setTotalScore(BigDecimal.ZERO);
        paper.setStatus(request.status() == null ? "DRAFT" : request.status());
        paper.setCreatedBy(SecurityUtils.currentUserId());
        paperMapper.insert(paper);
        return paper.getId();
    }

    @Transactional
    public void update(Long id, PaperSaveRequest request) {
        Paper paper = requireOwnedPaper(id);
        boolean toArchived = request.status() != null && "ARCHIVED".equals(request.status());
        boolean toDraftFromPublished = request.status() != null && "DRAFT".equals(request.status())
                && "PUBLISHED".equals(paper.getStatus());
        if (toArchived || toDraftFromPublished) {
            long referenced = assignmentMapper.selectCount(new LambdaQueryWrapper<Assignment>()
                    .eq(Assignment::getPaperId, id));
            if (referenced > 0) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE,
                        toArchived ? "试卷已被作业引用，无法归档" : "试卷已被作业引用，无法退回草稿");
            }
        }
        Paper update = new Paper();
        update.setId(id);
        update.setName(request.name().trim());
        update.setSubject(request.subject().trim());
        if (request.status() != null) {
            update.setStatus(request.status());
        }
        paperMapper.updateById(update);
    }

    /**
     * 软删除：paper 表无删除标记，以 ARCHIVED 表示停用；已被作业引用时拒绝。
     */
    @Transactional
    public void delete(Long id) {
        requireOwnedPaper(id);
        long referenced = assignmentMapper.selectCount(new LambdaQueryWrapper<Assignment>()
                .eq(Assignment::getPaperId, id));
        if (referenced > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "试卷已被作业引用，无法删除");
        }
        Paper update = new Paper();
        update.setId(id);
        update.setStatus("ARCHIVED");
        paperMapper.updateById(update);
    }

    /**
     * 全量覆盖组卷：待审核/已驳回/已停用的试题不得入卷；总分按题目分值求和回写。
     */
    @Transactional
    public void setQuestions(Long id, PaperQuestionsUpdateRequest request) {
        Paper paper = requireOwnedPaper(id);
        if (!"DRAFT".equals(paper.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "仅草稿状态的试卷可调整题目");
        }

        Set<Long> questionIds = request.items().stream().map(PaperQuestionsUpdateRequest.Item::questionId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (questionIds.size() != request.items().size()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "组卷题目存在重复试题");
        }
        Set<Integer> seqs = request.items().stream().map(PaperQuestionsUpdateRequest.Item::seq)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (seqs.size() != request.items().size()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "组卷题目存在重复题序");
        }

        Map<Long, Question> questions = questionMapper.selectBatchIds(questionIds).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            if (question == null || question.getStatus() == 0) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "试题不存在或已删除: " + questionId);
            }
            if (!"APPROVED".equals(question.getReviewStatus())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE,
                        "试题 " + questionId + " 尚未通过审核，不能组卷");
            }
            if (!java.util.Objects.equals(question.getCreatedBy(), SecurityUtils.currentUserId())
                    && !"PUBLIC".equals(question.getVisibility())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "试题不是公开题，不能组卷");
            }
        }

        BigDecimal total = BigDecimal.ZERO;
        for (PaperQuestionsUpdateRequest.Item item : request.items()) {
            total = total.add(item.score());
        }
        if (total.compareTo(MAX_TOTAL_SCORE) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "试卷总分超出上限 9999.99");
        }

        paperQuestionMapper.delete(new LambdaQueryWrapper<PaperQuestion>()
                .eq(PaperQuestion::getPaperId, id));
        for (PaperQuestionsUpdateRequest.Item item : request.items()) {
            PaperQuestion relation = new PaperQuestion();
            relation.setPaperId(id);
            relation.setQuestionId(item.questionId());
            relation.setSeq(item.seq());
            relation.setScore(item.score());
            paperQuestionMapper.insert(relation);
        }

        Paper update = new Paper();
        update.setId(id);
        update.setTotalScore(total);
        paperMapper.updateById(update);
    }

    /**
     * 组卷预览与总分校验。
     */
    public PaperPreviewResponse preview(Long id) {
        Paper paper = requireOwnedPaper(id);
        List<PaperQuestionItem> items = itemsOf(id);
        BigDecimal computed = items.stream()
                .map(PaperQuestionItem::score)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<String> warnings = new ArrayList<>();
        if (items.isEmpty()) {
            warnings.add("试卷尚未组卷");
        }
        if (paper.getTotalScore() != null && paper.getTotalScore().compareTo(computed) != 0) {
            warnings.add("试卷登记总分 " + paper.getTotalScore() + " 与题目合计 " + computed + " 不一致");
        }
        for (PaperQuestionItem item : items) {
            if (item.questionType() == null) {
                warnings.add("试题 " + item.questionId() + " 已不存在或已停用");
            } else if (!"APPROVED".equals(item.reviewStatus())) {
                warnings.add("试题 " + item.questionId() + " 未通过审核");
            }
        }
        boolean valid = warnings.isEmpty();
        return new PaperPreviewResponse(paper.getId(), paper.getName(), paper.getSubject(), paper.getStatus(),
                paper.getTotalScore(), computed, items.size(), valid, warnings, items);
    }

    // ---------- 内部 ----------

    private Paper requireOwnedPaper(Long id) {
        Paper paper = paperMapper.selectById(id);
        if (paper == null || "ARCHIVED".equals(paper.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "试卷不存在");
        }
        if (!Objects.equals(paper.getCreatedBy(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅试卷创建者可访问该试卷");
        }
        return paper;
    }

    private List<PaperQuestionItem> itemsOf(Long paperId) {
        List<PaperQuestion> relations = paperQuestionMapper.selectList(
                new LambdaQueryWrapper<PaperQuestion>()
                        .eq(PaperQuestion::getPaperId, paperId)
                        .orderByAsc(PaperQuestion::getSeq));
        if (relations.isEmpty()) {
            return List.of();
        }
        List<Long> questionIds = relations.stream().map(PaperQuestion::getQuestionId).toList();
        Map<Long, Question> questions = questionMapper.selectBatchIds(questionIds).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        return relations.stream()
                .map(relation -> {
                    Question question = questions.get(relation.getQuestionId());
                    return new PaperQuestionItem(relation.getQuestionId(), relation.getSeq(), relation.getScore(),
                            question == null || question.getStatus() == 0 ? null : question.getQuestionType(),
                            question == null ? null : question.getStem(),
                            question == null ? null : question.getDifficulty(),
                            question == null ? null : question.getReviewStatus());
                })
                .toList();
    }

    private Map<Long, Long> questionCounts(List<Long> paperIds) {
        if (paperIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (PaperQuestion relation : paperQuestionMapper.selectList(
                new LambdaQueryWrapper<PaperQuestion>().in(PaperQuestion::getPaperId, paperIds))) {
            counts.merge(relation.getPaperId(), 1L, Long::sum);
        }
        return counts;
    }
}
