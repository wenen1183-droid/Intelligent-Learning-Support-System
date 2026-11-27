package com.zhuxue.smartstudy.module.analytics.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.analytics.dto.ClassReportResponse;
import com.zhuxue.smartstudy.module.analytics.dto.ErrorTagStatItem;
import com.zhuxue.smartstudy.module.analytics.dto.HotWrongQuestionItem;
import com.zhuxue.smartstudy.module.analytics.dto.KnowledgeStatItem;
import com.zhuxue.smartstudy.module.analytics.dto.StudentReportResponse;
import com.zhuxue.smartstudy.module.analytics.dto.WeakPointItem;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.assignment.service.ClassScopeGuard;
import com.zhuxue.smartstudy.module.grading.entity.AnswerErrorTag;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.entity.ErrorTag;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerErrorTagMapper;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.grading.mapper.ErrorTagMapper;
import com.zhuxue.smartstudy.module.knowledge.entity.Knowledge;
import com.zhuxue.smartstudy.module.knowledge.entity.KnowledgePrerequisite;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgePrerequisiteMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.entity.QuestionKnowledge;
import com.zhuxue.smartstudy.module.question.mapper.QuestionKnowledgeMapper;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import com.zhuxue.smartstudy.security.ratelimit.SensitiveActionRateLimitGuard;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 学情诊断（原规格 4.4.5）。
 * 统计口径：只统计已批改作答（GRADED），提交状态限 GRADED；
 * 满分取 assignment_question 快照，得分为批改分。
 */
@Service
public class AnalyticsService {

    private static final BigDecimal WEAK_THRESHOLD = new BigDecimal("0.60");

    private static final BigDecimal ZERO_RATE = new BigDecimal("0.0000");

    private final SubmissionMapper submissionMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final AnswerRecordMapper answerRecordMapper;
    private final AnswerErrorTagMapper answerErrorTagMapper;
    private final ErrorTagMapper errorTagMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final KnowledgePrerequisiteMapper prerequisiteMapper;
    private final ClassMemberMapper classMemberMapper;
    private final SchoolClassMapper schoolClassMapper;
    private final UserMapper userMapper;
    private final ClassScopeGuard classScopeGuard;
    private final SensitiveActionRateLimitGuard sensitiveActionRateLimitGuard;

    public AnalyticsService(SubmissionMapper submissionMapper,
                            AssignmentQuestionMapper assignmentQuestionMapper,
                            AnswerRecordMapper answerRecordMapper,
                            AnswerErrorTagMapper answerErrorTagMapper,
                            ErrorTagMapper errorTagMapper,
                            QuestionMapper questionMapper,
                            QuestionKnowledgeMapper questionKnowledgeMapper,
                            KnowledgeMapper knowledgeMapper,
                            KnowledgePrerequisiteMapper prerequisiteMapper,
                            ClassMemberMapper classMemberMapper,
                            SchoolClassMapper schoolClassMapper,
                            UserMapper userMapper,
                            ClassScopeGuard classScopeGuard,
                            SensitiveActionRateLimitGuard sensitiveActionRateLimitGuard) {
        this.submissionMapper = submissionMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.answerRecordMapper = answerRecordMapper;
        this.answerErrorTagMapper = answerErrorTagMapper;
        this.errorTagMapper = errorTagMapper;
        this.questionMapper = questionMapper;
        this.questionKnowledgeMapper = questionKnowledgeMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.prerequisiteMapper = prerequisiteMapper;
        this.classMemberMapper = classMemberMapper;
        this.schoolClassMapper = schoolClassMapper;
        this.userMapper = userMapper;
        this.classScopeGuard = classScopeGuard;
        this.sensitiveActionRateLimitGuard = sensitiveActionRateLimitGuard;
    }

    public StudentReportResponse myReport(String subject, LocalDate startDate, LocalDate endDate) {
        if (!"STUDENT".equals(SecurityUtils.currentRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅学生可查看本人学情报告");
        }
        return buildStudentReport(SecurityUtils.currentUserId(), subject, startDate, endDate);
    }

    public StudentReportResponse studentReport(Long studentId, String subject,
                                               LocalDate startDate, LocalDate endDate) {
        String role = SecurityUtils.currentRole();
        if (role == null || "ADMIN".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "管理员不参与教学数据");
        }
        if ("STUDENT".equals(role)) {
            if (!Objects.equals(studentId, SecurityUtils.currentUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅本人可查看该学情报告");
            }
        } else if ("TEACHER".equals(role)) {
            requireTeacherCanSeeStudent(studentId);
        } else {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该学情报告");
        }
        return buildStudentReport(studentId, subject, startDate, endDate);
    }

    public ClassReportResponse classReport(Long classId, String subject,
                                           LocalDate startDate, LocalDate endDate) {
        requireTeacherOfClass(classId);
        SchoolClass clazz = schoolClassMapper.selectById(classId);
        if (clazz == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "班级不存在");
        }
        List<Long> studentIds = studentIdsOf(classId);
        Analysis analysis = analyze(studentIds, subject, startDate, endDate);
        return new ClassReportResponse(classId, clazz.getName(), subject, studentIds.size(),
                analysis.totalAnswers(), analysis.wrongAnswers(), analysis.errorRate(),
                analysis.knowledgeStats(), analysis.weakPoints(), analysis.hotWrongQuestions());
    }

    public List<WeakPointItem> classWeakPoints(Long classId, String subject,
                                               LocalDate startDate, LocalDate endDate) {
        requireTeacherOfClass(classId);
        return analyze(studentIdsOf(classId), subject, startDate, endDate).weakPoints();
    }

    /**
     * 学情导出（去标识明细）：不返回 studentId，学生以匿名编号表示，姓名脱敏；
     * 导出前校验班级任课关系并做频率限制，CSV 单元格防公式注入。
     */
    public byte[] exportCsv(Long classId, String subject, LocalDate startDate, LocalDate endDate) {
        requireTeacherOfClass(classId);
        sensitiveActionRateLimitGuard.acquire("EXPORT_ANALYTICS",
                SensitiveActionRateLimitGuard.EXPORT_PER_MINUTE);
        List<Long> studentIds = studentIdsOf(classId);
        Map<Long, User> users = studentIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("studentCode,studentName,knowledgeName,totalCount,wrongCount,errorRate\n");
        int index = 1;
        for (Long studentId : studentIds) {
            Analysis analysis = analyze(List.of(studentId), subject, startDate, endDate);
            String maskedName = maskName(users.get(studentId) == null ? null : users.get(studentId).getRealName());
            String studentCode = String.format("S%03d", index++);
            if (analysis.knowledgeStats().isEmpty()) {
                csv.append(studentCode).append(',').append(csvCell(maskedName))
                        .append(",,\n");
                continue;
            }
            for (KnowledgeStatItem stat : analysis.knowledgeStats()) {
                csv.append(studentCode).append(',')
                        .append(csvCell(maskedName)).append(',')
                        .append(csvCell(stat.name())).append(',')
                        .append(stat.totalCount()).append(',')
                        .append(stat.wrongCount()).append(',')
                        .append(stat.errorRate().toPlainString()).append('\n');
            }
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ---------- 报告构建 ----------

    private StudentReportResponse buildStudentReport(Long studentId, String subject,
                                                     LocalDate startDate, LocalDate endDate) {
        User student = userMapper.selectById(studentId);
        if (student == null || !"STUDENT".equals(student.getRole())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "学生不存在");
        }
        Analysis analysis = analyze(List.of(studentId), subject, startDate, endDate);
        List<Long> recommended = recommendedQuestionIds(studentId, analysis.weakPoints());
        String advice = adviceOf(analysis.weakPoints(), analysis.prerequisiteGaps(), recommended);
        return new StudentReportResponse(studentId, student.getRealName(), subject,
                analysis.totalAnswers(), analysis.wrongAnswers(), analysis.errorRate(),
                analysis.knowledgeStats(), analysis.errorTagDistribution(),
                analysis.weakPoints(), analysis.prerequisiteGaps(), advice, recommended);
    }

    // ---------- 统计核心 ----------

    private Analysis analyze(List<Long> studentIds, String subject, LocalDate startDate, LocalDate endDate) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Analysis.empty();
        }
        LambdaQueryWrapper<Submission> submissionQuery = new LambdaQueryWrapper<Submission>()
                .in(Submission::getStudentId, studentIds)
                .in(Submission::getStatus, "GRADED");
        if (startDate != null) {
            submissionQuery.ge(Submission::getCreatedAt, startDate.atStartOfDay());
        }
        if (endDate != null) {
            submissionQuery.le(Submission::getCreatedAt, endDate.atTime(LocalTime.MAX));
        }
        List<Submission> submissions = submissionMapper.selectList(submissionQuery);
        if (submissions.isEmpty()) {
            return Analysis.empty();
        }
        Map<Long, Submission> submissionsById = submissions.stream()
                .collect(Collectors.toMap(Submission::getId, s -> s));
        Set<Long> assignmentIds = submissions.stream().map(Submission::getAssignmentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());

        Map<String, BigDecimal> maxScores = new HashMap<>();
        if (!assignmentIds.isEmpty()) {
            List<AssignmentQuestion> relations = assignmentQuestionMapper.selectList(
                    new LambdaQueryWrapper<AssignmentQuestion>()
                            .in(AssignmentQuestion::getAssignmentId, assignmentIds));
            for (AssignmentQuestion relation : relations) {
                maxScores.put(scoreKey(relation.getAssignmentId(), relation.getQuestionId()), relation.getScore());
            }
        }

        LambdaQueryWrapper<AnswerRecord> answerQuery = new LambdaQueryWrapper<AnswerRecord>()
                .in(AnswerRecord::getSubmissionId, submissionsById.keySet())
                .eq(AnswerRecord::getGradeStatus, "GRADED");
        if (startDate != null) {
            answerQuery.ge(AnswerRecord::getCreatedAt, startDate.atStartOfDay());
        }
        if (endDate != null) {
            answerQuery.le(AnswerRecord::getCreatedAt, endDate.atTime(LocalTime.MAX));
        }
        List<AnswerRecord> answers = answerRecordMapper.selectList(answerQuery);
        if (answers.isEmpty()) {
            return Analysis.empty();
        }

        Set<Long> questionIds = answers.stream().map(AnswerRecord::getQuestionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Question> questions = questionIds.isEmpty() ? Map.of()
                : questionMapper.selectBatchIds(questionIds).stream()
                .collect(Collectors.toMap(Question::getId, q -> q));

        String targetSubject = subject == null ? null : subject.trim();
        List<AnswerRecord> effectiveAnswers = answers.stream().filter(answer -> {
            Question question = questions.get(answer.getQuestionId());
            if (question == null) {
                return false;
            }
            return targetSubject == null || targetSubject.isBlank()
                    || targetSubject.equals(question.getSubject());
        }).toList();

        Map<Long, Long> primaryKnowledge = primaryKnowledgeOf(questionIds);

        int totalAnswers = 0;
        int wrongAnswers = 0;
        Map<Long, int[]> knowledgeCounts = new HashMap<>();
        Map<Long, int[]> questionCounts = new HashMap<>();
        List<Long> wrongAnswerIds = new ArrayList<>();
        for (AnswerRecord answer : effectiveAnswers) {
            Submission submission = submissionsById.get(answer.getSubmissionId());
            if (submission == null) {
                continue;
            }
            BigDecimal maxScore = maxScores.get(scoreKey(submission.getAssignmentId(), answer.getQuestionId()));
            if (maxScore == null) {
                continue;
            }
            BigDecimal effective = effectiveScore(answer);
            boolean wrong = effective.compareTo(maxScore) < 0;

            totalAnswers++;
            int[] questionCount = questionCounts.computeIfAbsent(answer.getQuestionId(), k -> new int[2]);
            questionCount[0]++;
            if (wrong) {
                questionCount[1]++;
                wrongAnswers++;
                wrongAnswerIds.add(answer.getId());
            }

            Long knowledgeId = primaryKnowledge.get(answer.getQuestionId());
            if (knowledgeId != null) {
                int[] knowledgeCount = knowledgeCounts.computeIfAbsent(knowledgeId, k -> new int[2]);
                knowledgeCount[0]++;
                if (wrong) {
                    knowledgeCount[1]++;
                }
            }
        }

        Map<Long, Knowledge> knowledgeMap = knowledgeMapOf(knowledgeCounts.keySet());
        List<KnowledgeStatItem> knowledgeStats = knowledgeCounts.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new KnowledgeStatItem(entry.getKey(), nameOf(knowledgeMap, entry.getKey()),
                        entry.getValue()[0], entry.getValue()[1], rate(entry.getValue()[1], entry.getValue()[0])))
                .toList();

        List<WeakPointItem> weakPoints = knowledgeStats.stream()
                .filter(stat -> stat.errorRate().compareTo(WEAK_THRESHOLD) >= 0)
                .map(stat -> new WeakPointItem(stat.knowledgeId(), stat.name(), stat.errorRate()))
                .sorted(Comparator.comparing(WeakPointItem::errorRate).reversed())
                .limit(10)
                .toList();

        List<WeakPointItem> prerequisiteGaps = prerequisiteGapsOf(weakPoints, knowledgeCounts, knowledgeMap);
        List<ErrorTagStatItem> tagDistribution = errorTagDistributionOf(wrongAnswerIds);
        List<HotWrongQuestionItem> hotWrongQuestions = hotWrongQuestionsOf(questionCounts, questions);

        return new Analysis(totalAnswers, wrongAnswers, rate(wrongAnswers, totalAnswers),
                knowledgeStats, tagDistribution, weakPoints, prerequisiteGaps, hotWrongQuestions);
    }

    private BigDecimal effectiveScore(AnswerRecord answer) {
        return answer.getScore() == null ? BigDecimal.ZERO : answer.getScore();
    }

    private Map<Long, Long> primaryKnowledgeOf(Set<Long> questionIds) {
        Map<Long, Long> result = new HashMap<>();
        if (questionIds.isEmpty()) {
            return result;
        }
        List<QuestionKnowledge> relations = questionKnowledgeMapper.selectList(
                new LambdaQueryWrapper<QuestionKnowledge>()
                        .in(QuestionKnowledge::getQuestionId, questionIds));
        for (QuestionKnowledge relation : relations) {
            if (relation.getIsPrimary() != null && relation.getIsPrimary() == 1) {
                result.put(relation.getQuestionId(), relation.getKnowledgeId());
            } else {
                result.putIfAbsent(relation.getQuestionId(), relation.getKnowledgeId());
            }
        }
        return result;
    }

    private Map<Long, Knowledge> knowledgeMapOf(Set<Long> knowledgeIds) {
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            return Map.of();
        }
        return knowledgeMapper.selectBatchIds(knowledgeIds).stream()
                .collect(Collectors.toMap(Knowledge::getId, k -> k));
    }

    private List<WeakPointItem> prerequisiteGapsOf(List<WeakPointItem> weakPoints,
                                                   Map<Long, int[]> knowledgeCounts,
                                                   Map<Long, Knowledge> knowledgeMap) {
        if (weakPoints.isEmpty()) {
            return List.of();
        }
        Set<Long> weakIds = weakPoints.stream().map(WeakPointItem::knowledgeId)
                .collect(Collectors.toSet());
        List<KnowledgePrerequisite> prerequisites = prerequisiteMapper.selectList(
                new LambdaQueryWrapper<KnowledgePrerequisite>()
                        .in(KnowledgePrerequisite::getKnowledgeId, weakIds));
        Set<Long> gapIds = new LinkedHashSet<>();
        for (KnowledgePrerequisite prerequisite : prerequisites) {
            int[] counts = knowledgeCounts.get(prerequisite.getPrerequisiteId());
            if (counts != null && counts[0] > 0
                    && rate(counts[1], counts[0]).compareTo(WEAK_THRESHOLD) >= 0) {
                gapIds.add(prerequisite.getPrerequisiteId());
            }
        }
        if (gapIds.isEmpty()) {
            return List.of();
        }
        Map<Long, Knowledge> gaps = knowledgeMapOf(gapIds);
        return gapIds.stream()
                .map(id -> new WeakPointItem(id, nameOf(gaps, id),
                        rate(knowledgeCounts.get(id)[1], knowledgeCounts.get(id)[0])))
                .sorted(Comparator.comparing(WeakPointItem::errorRate).reversed())
                .limit(10)
                .toList();
    }

    private List<ErrorTagStatItem> errorTagDistributionOf(List<Long> wrongAnswerIds) {
        if (wrongAnswerIds.isEmpty()) {
            return List.of();
        }
        List<AnswerErrorTag> relations = answerErrorTagMapper.selectList(
                new LambdaQueryWrapper<AnswerErrorTag>()
                        .in(AnswerErrorTag::getAnswerId, wrongAnswerIds));
        if (relations.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> counts = new HashMap<>();
        for (AnswerErrorTag relation : relations) {
            counts.merge(relation.getErrorTagId(), 1, Integer::sum);
        }
        Map<Long, ErrorTag> tags = errorTagMapper.selectBatchIds(counts.keySet()).stream()
                .collect(Collectors.toMap(ErrorTag::getId, t -> t));
        return counts.entrySet().stream()
                .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
                .map(entry -> {
                    ErrorTag tag = tags.get(entry.getKey());
                    return new ErrorTagStatItem(tag == null ? "UNKNOWN" : tag.getCode(),
                            tag == null ? "未知错因" : tag.getName(), entry.getValue());
                })
                .toList();
    }

    private List<HotWrongQuestionItem> hotWrongQuestionsOf(Map<Long, int[]> questionCounts,
                                                           Map<Long, Question> questions) {
        return questionCounts.entrySet().stream()
                .filter(entry -> entry.getValue()[1] > 0)
                .sorted((a, b) -> Integer.compare(b.getValue()[1], a.getValue()[1]))
                .limit(20)
                .map(entry -> {
                    Question question = questions.get(entry.getKey());
                    return new HotWrongQuestionItem(entry.getKey(),
                            question == null ? "" : question.getStem(),
                            entry.getValue()[1], entry.getValue()[0],
                            rate(entry.getValue()[1], entry.getValue()[0]));
                })
                .toList();
    }

    private List<Long> recommendedQuestionIds(Long studentId, List<WeakPointItem> weakPoints) {
        if (weakPoints.isEmpty()) {
            return List.of();
        }
        Set<Long> knowledgeIds = weakPoints.stream().map(WeakPointItem::knowledgeId)
                .collect(Collectors.toSet());
        List<QuestionKnowledge> relations = questionKnowledgeMapper.selectList(
                new LambdaQueryWrapper<QuestionKnowledge>()
                        .in(QuestionKnowledge::getKnowledgeId, knowledgeIds));
        Set<Long> candidateIds = relations.stream().map(QuestionKnowledge::getQuestionId)
                .collect(Collectors.toSet());
        if (candidateIds.isEmpty()) {
            return List.of();
        }
        List<Question> candidates = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .in(Question::getId, candidateIds)
                .eq(Question::getStatus, 1)
                .eq(Question::getReviewStatus, "APPROVED")
                .orderByAsc(Question::getId));
        Set<Long> answered = answerRecordMapper.selectList(new LambdaQueryWrapper<AnswerRecord>()
                        .eq(AnswerRecord::getStudentId, studentId))
                .stream()
                .map(AnswerRecord::getQuestionId)
                .collect(Collectors.toSet());
        return candidates.stream()
                .map(Question::getId)
                .filter(id -> !answered.contains(id))
                .limit(20)
                .toList();
    }

    private String adviceOf(List<WeakPointItem> weakPoints, List<WeakPointItem> prerequisiteGaps,
                            List<Long> recommended) {
        if (weakPoints.isEmpty()) {
            return "暂无足够数据，建议先完成更多练习。";
        }
        String first = prerequisiteGaps.isEmpty() ? weakPoints.get(0).name() : prerequisiteGaps.get(0).name();
        int count = recommended.isEmpty() ? 5 : recommended.size();
        return "建议先复习 " + first + "，再完成 " + count + " 道基础题。";
    }

    // ---------- 权限与工具 ----------

    private void requireTeacherOfClass(Long classId) {
        if (!"TEACHER".equals(SecurityUtils.currentRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅本班任课教师可查看学情数据");
        }
        classScopeGuard.requireTeacherInClass(classId, null);
    }

    private void requireTeacherCanSeeStudent(Long studentId) {
        Set<Long> teacherClassIds = classScopeGuard.teacherClassIds();
        Set<Long> studentClassIds = classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getUserId, studentId)
                        .eq(ClassMember::getMemberRole, "STUDENT"))
                .stream()
                .map(ClassMember::getClassId)
                .collect(Collectors.toSet());
        boolean sameClass = studentClassIds.stream().anyMatch(teacherClassIds::contains);
        if (!sameClass) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅本班教师可查看该学生报告");
        }
    }

    private List<Long> studentIdsOf(Long classId) {
        return classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getClassId, classId)
                        .eq(ClassMember::getMemberRole, "STUDENT"))
                .stream()
                .map(ClassMember::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    private BigDecimal rate(int wrong, int total) {
        if (total <= 0) {
            return ZERO_RATE;
        }
        return BigDecimal.valueOf(wrong).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
    }

    private String nameOf(Map<Long, Knowledge> map, Long knowledgeId) {
        Knowledge knowledge = map.get(knowledgeId);
        return knowledge == null || knowledge.getName() == null ? "知识点" + knowledgeId : knowledge.getName();
    }

    private String scoreKey(Long assignmentId, Long questionId) {
        return assignmentId + "_" + questionId;
    }

    private String maskName(String name) {
        if (name == null || name.isBlank()) {
            return "***";
        }
        return name.substring(0, 1) + "***";
    }

    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        // CSV 公式注入防护：以 = + - @ 或制表符/回车开头的单元格加单引号前缀
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n")) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }

    private record Analysis(int totalAnswers, int wrongAnswers, BigDecimal errorRate,
                            List<KnowledgeStatItem> knowledgeStats,
                            List<ErrorTagStatItem> errorTagDistribution,
                            List<WeakPointItem> weakPoints,
                            List<WeakPointItem> prerequisiteGaps,
                            List<HotWrongQuestionItem> hotWrongQuestions) {

        static Analysis empty() {
            return new Analysis(0, 0, ZERO_RATE, List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }
}
