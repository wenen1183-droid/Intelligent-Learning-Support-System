package com.zhuxue.smartstudy.module.assignment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.assignment.dto.WrongQuestionItem;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.entity.QuestionKnowledge;
import com.zhuxue.smartstudy.module.question.mapper.QuestionKnowledgeMapper;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 本人错题本（接口清单 2.6 GET /me/wrong-questions），仅学生本人。
 * V2.11 M3：教师人工复核流程已删除，本服务仅保留错题查询能力。
 */
@Service
public class WrongQuestionService {

    private static final Logger log = LoggerFactory.getLogger(WrongQuestionService.class);
    private static final String KEY_OF_MAX_SCORE = "%d-%d";

    private final AnswerRecordMapper answerRecordMapper;
    private final SubmissionMapper submissionMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final ObjectMapper objectMapper;

    public WrongQuestionService(AnswerRecordMapper answerRecordMapper,
                                SubmissionMapper submissionMapper,
                                AssignmentQuestionMapper assignmentQuestionMapper,
                                QuestionMapper questionMapper,
                                QuestionKnowledgeMapper questionKnowledgeMapper,
                                ObjectMapper objectMapper) {
        this.answerRecordMapper = answerRecordMapper;
        this.submissionMapper = submissionMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.questionMapper = questionMapper;
        this.questionKnowledgeMapper = questionKnowledgeMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 本人错题（无参考答案）：得分低于该题满分的作答记录。
     */
    public PageResult<WrongQuestionItem> wrongQuestions(int page, int size, Long knowledgeId) {
        Long studentId = SecurityUtils.currentUserId();
        List<AnswerRecord> records = answerRecordMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                .eq(AnswerRecord::getStudentId, studentId)
                .eq(AnswerRecord::getGradeStatus, "GRADED")
                .orderByDesc(AnswerRecord::getId)
                .last("LIMIT 500"));
        if (records.isEmpty()) {
            return new PageResult<>(List.of(), 0, page, size);
        }

        Map<Long, Submission> submissions = submissionMapper
                .selectBatchIds(records.stream().map(AnswerRecord::getSubmissionId).distinct().toList())
                .stream().collect(Collectors.toMap(Submission::getId, Function.identity()));
        Map<String, BigDecimal> maxScores = maxScores(submissions.values().stream().toList());
        Map<Long, Question> questions = questions(records.stream()
                .map(AnswerRecord::getQuestionId).distinct().toList());

        Set<Long> knowledgeQuestionIds = null;
        if (knowledgeId != null) {
            knowledgeQuestionIds = questionKnowledgeMapper.selectList(new LambdaQueryWrapper<QuestionKnowledge>()
                            .eq(QuestionKnowledge::getKnowledgeId, knowledgeId))
                    .stream().map(QuestionKnowledge::getQuestionId).collect(Collectors.toSet());
        }

        Set<Long> filterIds = knowledgeQuestionIds;
        List<WrongQuestionItem> items = records.stream()
                .map(record -> {
                    Submission submission = submissions.get(record.getSubmissionId());
                    Question question = questions.get(record.getQuestionId());
                    if (submission == null || question == null) {
                        return null;
                    }
                    BigDecimal maxScore = maxScores.getOrDefault(
                            key(submission.getAssignmentId(), record.getQuestionId()), BigDecimal.ZERO);
                    BigDecimal score = record.getScore() == null ? BigDecimal.ZERO : record.getScore();
                    if (score.compareTo(maxScore) >= 0) {
                        return null;
                    }
                    if (filterIds != null && !filterIds.contains(record.getQuestionId())) {
                        return null;
                    }
                    return new WrongQuestionItem(record.getId(), record.getQuestionId(), question.getSubject(),
                            question.getQuestionType(), question.getStem(),
                            parseOptions(question.getOptionsJson()), record.getStudentAnswer(), score, maxScore,
                            record.getCreatedAt());
                })
                .filter(Objects::nonNull)
                .toList();

        int from = Math.min((page - 1) * size, items.size());
        int to = Math.min(from + size, items.size());
        return new PageResult<>(items.subList(from, to), items.size(), page, size);
    }

    // ---------- 内部 ----------

    private Map<Long, Question> questions(List<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Map.of();
        }
        return questionMapper.selectBatchIds(questionIds).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
    }

    private Map<String, BigDecimal> maxScores(List<Submission> submissions) {
        if (submissions.isEmpty()) {
            return Map.of();
        }
        List<Long> assignmentIds = submissions.stream()
                .map(Submission::getAssignmentId).distinct().toList();
        Map<String, BigDecimal> scores = new HashMap<>();
        for (AssignmentQuestion relation : assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .in(AssignmentQuestion::getAssignmentId, assignmentIds))) {
            scores.put(key(relation.getAssignmentId(), relation.getQuestionId()), relation.getScore());
        }
        return scores;
    }

    private String key(Long assignmentId, Long questionId) {
        return String.format(KEY_OF_MAX_SCORE, assignmentId, questionId);
    }

    private List<OptionDto> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<OptionDto>>() {
            });
        } catch (Exception e) {
            log.warn("选项 JSON 解析失败，返回空列表");
            return List.of();
        }
    }
}
