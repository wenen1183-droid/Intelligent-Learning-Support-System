package com.zhuxue.smartstudy.module.assignment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentDetailResponse;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentListItem;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentQuestionView;
import com.zhuxue.smartstudy.module.assignment.dto.AssignmentSaveRequest;
import com.zhuxue.smartstudy.module.assignment.dto.SubmissionListItem;
import com.zhuxue.smartstudy.module.assignment.entity.Assignment;
import com.zhuxue.smartstudy.module.assignment.entity.AssignmentQuestion;
import com.zhuxue.smartstudy.module.assignment.entity.Submission;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.AssignmentQuestionMapper;
import com.zhuxue.smartstudy.module.assignment.mapper.SubmissionMapper;
import com.zhuxue.smartstudy.module.paper.entity.Paper;
import com.zhuxue.smartstudy.module.paper.entity.PaperQuestion;
import com.zhuxue.smartstudy.module.paper.mapper.PaperMapper;
import com.zhuxue.smartstudy.module.paper.mapper.PaperQuestionMapper;
import com.zhuxue.smartstudy.module.question.dto.OptionDto;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.module.user.entity.User;
import com.zhuxue.smartstudy.module.user.mapper.UserMapper;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
 * 作业布置（接口清单 2.6 /assignments）。
 * 读接口按 class_member 数据域放开给本班师生；写接口限作业创建者本人（T*）。
 */
@Service
public class AssignmentService {

    private static final Logger log = LoggerFactory.getLogger(AssignmentService.class);
    private static final BigDecimal MAX_TOTAL_SCORE = new BigDecimal("9999.99");

    private final AssignmentMapper assignmentMapper;
    private final AssignmentQuestionMapper assignmentQuestionMapper;
    private final SubmissionMapper submissionMapper;
    private final QuestionMapper questionMapper;
    private final PaperMapper paperMapper;
    private final PaperQuestionMapper paperQuestionMapper;
    private final SchoolClassMapper schoolClassMapper;
    private final UserMapper userMapper;
    private final ClassScopeGuard classScopeGuard;
    private final ObjectMapper objectMapper;

    public AssignmentService(AssignmentMapper assignmentMapper,
                             AssignmentQuestionMapper assignmentQuestionMapper,
                             SubmissionMapper submissionMapper,
                             QuestionMapper questionMapper,
                             PaperMapper paperMapper,
                             PaperQuestionMapper paperQuestionMapper,
                             SchoolClassMapper schoolClassMapper,
                             UserMapper userMapper,
                             ClassScopeGuard classScopeGuard,
                             ObjectMapper objectMapper) {
        this.assignmentMapper = assignmentMapper;
        this.assignmentQuestionMapper = assignmentQuestionMapper;
        this.submissionMapper = submissionMapper;
        this.questionMapper = questionMapper;
        this.paperMapper = paperMapper;
        this.paperQuestionMapper = paperQuestionMapper;
        this.schoolClassMapper = schoolClassMapper;
        this.userMapper = userMapper;
        this.classScopeGuard = classScopeGuard;
        this.objectMapper = objectMapper;
    }

    public PageResult<AssignmentListItem> page(int page, int size, Long classId, String status) {
        Long userId = SecurityUtils.currentUserId();
        LambdaQueryWrapper<Assignment> wrapper = new LambdaQueryWrapper<>();

        if ("STUDENT".equals(SecurityUtils.currentRole())) {
            List<Long> classIds = classScopeGuard.classIdsOf(userId, "STUDENT");
            if (classIds.isEmpty()) {
                return new PageResult<>(List.of(), 0, page, size);
            }
            if (classId != null && !classIds.contains(classId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅可查看本班作业");
            }
            wrapper.in(Assignment::getClassId, classId == null ? classIds : List.of(classId))
                    .eq(Assignment::getStatus, "PUBLISHED");
        } else {
            Set<Long> teacherClassIds = classScopeGuard.teacherClassIds();
            if (classId != null && !teacherClassIds.contains(classId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅可查看任课班级的作业");
            }
            if (teacherClassIds.isEmpty()) {
                wrapper.eq(Assignment::getTeacherId, userId);
            } else {
                wrapper.and(w -> w.eq(Assignment::getTeacherId, userId)
                        .or()
                        .in(Assignment::getClassId, classId == null ? teacherClassIds : List.of(classId)));
            }
            if (status != null && !status.isBlank()) {
                wrapper.eq(Assignment::getStatus, status.trim());
            }
        }
        wrapper.orderByDesc(Assignment::getId);

        Page<Assignment> result = assignmentMapper.selectPage(new Page<>(page, size), wrapper);
        List<Assignment> records = result.getRecords();
        if (records.isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }

        List<Long> ids = records.stream().map(Assignment::getId).toList();
        Map<Long, Long> questionCounts = countQuestions(ids);
        Map<Long, Long> submissionCounts = countSubmissions(ids);
        Map<Long, String> classNames = classNames(records.stream().map(Assignment::getClassId).distinct().toList());

        List<AssignmentListItem> list = records.stream()
                .map(a -> new AssignmentListItem(a.getId(), a.getClassId(), classNames.get(a.getClassId()),
                        a.getPaperId(), a.getTitle(), a.getTeacherId(), a.getStartAt(), a.getDueAt(), a.getStatus(),
                        a.getAllowLate(), questionCounts.getOrDefault(a.getId(), 0L),
                        submissionCounts.getOrDefault(a.getId(), 0L), a.getCreatedAt()))
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    /**
     * 详情。学生侧不含参考答案，且仅可见已发布作业。
     */
    public AssignmentDetailResponse detail(Long id) {
        Assignment assignment = requireAssignment(id);
        boolean student = "STUDENT".equals(SecurityUtils.currentRole());
        if (student) {
            classScopeGuard.requireStudentInClass(assignment.getClassId());
            if (!"PUBLISHED".equals(assignment.getStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "作业不存在或尚未发布");
            }
        } else {
            classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        }

        List<AssignmentQuestionView> items = itemsOf(id, !student);
        AssignmentDetailResponse.SubmissionBrief brief = null;
        if (student) {
            Submission latest = submissionMapper.selectOne(new LambdaQueryWrapper<Submission>()
                    .eq(Submission::getAssignmentId, id)
                    .eq(Submission::getStudentId, SecurityUtils.currentUserId())
                    .orderByDesc(Submission::getAttemptNo)
                    .last("LIMIT 1"));
            if (latest != null) {
                brief = new AssignmentDetailResponse.SubmissionBrief(latest.getId(), latest.getAttemptNo(),
                        latest.getStatus(), latest.getTotalScore());
            }
        }
        return new AssignmentDetailResponse(assignment.getId(), assignment.getClassId(),
                className(assignment.getClassId()), assignment.getPaperId(), assignment.getTitle(),
                assignment.getDescription(), assignment.getTeacherId(), assignment.getStartAt(),
                assignment.getDueAt(), assignment.getStatus(), assignment.getAllowLate(),
                assignment.getSubjectiveGradeMode(),
                assignment.getCreatedAt(), assignment.getUpdatedAt(), items, brief);
    }

    @Transactional
    public Long create(AssignmentSaveRequest request) {
        Long userId = SecurityUtils.currentUserId();
        if (!classScopeGuard.isMember(request.classId(), userId, "TEACHER")) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅可在本人任课班级布置作业");
        }
        validateTimes(request);
        List<ItemSnapshot> items = resolveItems(request);

        Assignment assignment = new Assignment();
        assignment.setClassId(request.classId());
        assignment.setPaperId(request.paperId());
        assignment.setTitle(request.title().trim());
        assignment.setDescription(request.description());
        assignment.setTeacherId(userId);
        assignment.setStartAt(request.startAt());
        assignment.setDueAt(request.dueAt());
        assignment.setAllowLate(Boolean.TRUE.equals(request.allowLate()) ? 1 : 0);
        assignment.setSubjectiveGradeMode(normalizeGradeMode(request.subjectiveGradeMode(), true));
        assignment.setStatus("DRAFT");
        assignmentMapper.insert(assignment);
        insertItems(assignment.getId(), items);
        return assignment.getId();
    }

    @Transactional
    public void update(Long id, AssignmentSaveRequest request) {
        Assignment assignment = requireOwnedAssignment(id);
        if (!"DRAFT".equals(assignment.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅草稿状态的作业可修改");
        }
        validateTimes(request);
        boolean replaceItems = (request.questionItems() != null && !request.questionItems().isEmpty())
                || (request.paperId() != null && !request.paperId().equals(assignment.getPaperId()));
        if (replaceItems) {
            List<ItemSnapshot> items = resolveItems(request);
            assignmentQuestionMapper.delete(new LambdaQueryWrapper<AssignmentQuestion>()
                    .eq(AssignmentQuestion::getAssignmentId, id));
            insertItems(id, items);
        }

        Assignment update = new Assignment();
        update.setId(id);
        update.setPaperId(request.paperId());
        update.setTitle(request.title().trim());
        update.setDescription(request.description());
        update.setStartAt(request.startAt());
        update.setDueAt(request.dueAt());
        update.setAllowLate(Boolean.TRUE.equals(request.allowLate()) ? 1 : 0);
        // V2.11：修改作业不传 subjectiveGradeMode 则保持原值；已发布作业不允许改批改方式
        String mode = normalizeGradeMode(request.subjectiveGradeMode(), false);
        if (mode != null) {
            update.setSubjectiveGradeMode(mode);
        }
        assignmentMapper.updateById(update);
    }

    /**
     * V2.11：主观题批改方式归一化。create=true 时缺省 ON_DEMAND（新作业默认教师选择后触发）；
     * update 时缺省 null（保持原值）；非法值报 400。历史作业保持 AUTO，不批量改写。
     */
    private String normalizeGradeMode(String mode, boolean create) {
        if (mode == null || mode.isBlank()) {
            return create ? "ON_DEMAND" : null;
        }
        String upper = mode.trim().toUpperCase();
        if (!AssignmentSaveRequest.GRADE_MODES.contains(upper)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "主观题批改方式必须是 MANUAL / ON_DEMAND / AUTO");
        }
        return upper;
    }

    /**
     * 物理删除：assignment 与 assignment_question 均无删除标记；仅 DRAFT 且无提交记录时允许。
     */
    @Transactional
    public void delete(Long id) {
        Assignment assignment = requireOwnedAssignment(id);
        if (!"DRAFT".equals(assignment.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅草稿状态的作业可删除");
        }
        long submissions = submissionMapper.selectCount(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getAssignmentId, id));
        if (submissions > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业已有学生提交，无法删除");
        }
        assignmentQuestionMapper.delete(new LambdaQueryWrapper<AssignmentQuestion>()
                .eq(AssignmentQuestion::getAssignmentId, id));
        assignmentMapper.deleteById(id);
    }

    /**
     * 发布：题目快照即此前的 assignment_question 记录，发布后不可再改（接口清单 2.6）。
     */
    @Transactional
    public void publish(Long id) {
        Assignment assignment = requireOwnedAssignment(id);
        if (!"DRAFT".equals(assignment.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅草稿状态的作业可发布");
        }
        long questions = assignmentQuestionMapper.selectCount(new LambdaQueryWrapper<AssignmentQuestion>()
                .eq(AssignmentQuestion::getAssignmentId, id));
        if (questions == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业尚未配置题目，无法发布");
        }
        long pending = questionMapper.selectCount(new LambdaQueryWrapper<Question>()
                .in(Question::getId, questionIdsOf(id))
                .ne(Question::getReviewStatus, "APPROVED"));
        if (pending > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业含未通过审核的试题，无法发布");
        }
        Assignment update = new Assignment();
        update.setId(id);
        update.setStatus("PUBLISHED");
        assignmentMapper.updateById(update);
    }

    public PageResult<SubmissionListItem> submissions(Long assignmentId, int page, int size, String status) {
        Assignment assignment = requireAssignment(assignmentId);
        classScopeGuard.requireTeacherInClass(assignment.getClassId(), assignment.getTeacherId());
        if (!"PUBLISHED".equals(assignment.getStatus()) && !"CLOSED".equals(assignment.getStatus())) {
            return new PageResult<>(List.of(), 0, page, size);
        }

        LambdaQueryWrapper<Submission> wrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getAssignmentId, assignmentId)
                .orderByDesc(Submission::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(Submission::getStatus, status.trim());
        }
        Page<Submission> result = submissionMapper.selectPage(new Page<>(page, size), wrapper);

        List<Submission> records = result.getRecords();
        Map<Long, User> users = records.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(records.stream().map(Submission::getStudentId).distinct().toList())
                        .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        List<SubmissionListItem> list = records.stream()
                .map(s -> {
                    User user = users.get(s.getStudentId());
                    return new SubmissionListItem(s.getId(), s.getStudentId(),
                            user == null ? null : user.getRealName(), s.getAttemptNo(), s.getStatus(),
                            s.getTotalScore(), s.getSubmittedAt(), s.getGradedAt(), s.getCreatedAt());
                })
                .toList();
        return new PageResult<>(list, result.getTotal(), page, size);
    }

    // ---------- 内部 ----------

    public Assignment requireAssignment(Long id) {
        Assignment assignment = assignmentMapper.selectById(id);
        if (assignment == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "作业不存在");
        }
        return assignment;
    }

    private Assignment requireOwnedAssignment(Long id) {
        Assignment assignment = requireAssignment(id);
        if (!Objects.equals(assignment.getTeacherId(), SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅作业布置教师可操作该作业");
        }
        return assignment;
    }

    private void validateTimes(AssignmentSaveRequest request) {
        if (request.startAt() != null && request.dueAt() != null
                && request.dueAt().isBefore(request.startAt())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "截止时间必须晚于开始时间");
        }
    }

    private List<ItemSnapshot> resolveItems(AssignmentSaveRequest request) {
        if (request.questionItems() != null && !request.questionItems().isEmpty()) {
            Set<Long> questionIds = request.questionItems().stream()
                    .map(AssignmentSaveRequest.Item::questionId)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (questionIds.size() != request.questionItems().size()) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业题目存在重复试题");
            }
            Set<Integer> seqs = request.questionItems().stream()
                    .map(AssignmentSaveRequest.Item::seq)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (seqs.size() != request.questionItems().size()) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业题目存在重复题序");
            }
            BigDecimal total = BigDecimal.ZERO;
            Map<Long, Question> questions = questionMapper.selectBatchIds(questionIds).stream()
                    .collect(Collectors.toMap(Question::getId, Function.identity()));
            List<ItemSnapshot> snapshots = new ArrayList<>();
            for (AssignmentSaveRequest.Item item : request.questionItems()) {
                Question question = questions.get(item.questionId());
                if (question == null || question.getStatus() == 0) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "试题不存在或已删除: " + item.questionId());
                }
                if (!"APPROVED".equals(question.getReviewStatus())) {
                    throw new BusinessException(ErrorCode.BUSINESS_RULE,
                            "试题 " + item.questionId() + " 尚未通过审核，不能布置作业");
                }
                if (!java.util.Objects.equals(question.getCreatedBy(), SecurityUtils.currentUserId())
                        && !"PUBLIC".equals(question.getVisibility())) {
                    throw new BusinessException(ErrorCode.BUSINESS_RULE, "试题不是公开题，不能布置作业");
                }
                total = total.add(item.score());
                snapshots.add(new ItemSnapshot(item.questionId(), item.seq(), item.score()));
            }
            if (total.compareTo(MAX_TOTAL_SCORE) > 0) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业总分超出上限 9999.99");
            }
            return snapshots;
        }

        if (request.paperId() != null) {
            Paper paper = paperMapper.selectById(request.paperId());
            if (paper == null || "ARCHIVED".equals(paper.getStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "试卷不存在或已停用");
            }
            List<PaperQuestion> relations = paperQuestionMapper.selectList(new LambdaQueryWrapper<PaperQuestion>()
                    .eq(PaperQuestion::getPaperId, paper.getId())
                    .orderByAsc(PaperQuestion::getSeq));
            if (relations.isEmpty()) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "试卷尚未组卷，无法据此布置作业");
            }
            return relations.stream()
                    .map(r -> new ItemSnapshot(r.getQuestionId(), r.getSeq(), r.getScore()))
                    .toList();
        }
        throw new BusinessException(ErrorCode.BUSINESS_RULE, "作业题目不能为空：请提供 questionItems 或 paperId");
    }

    private void insertItems(Long assignmentId, List<ItemSnapshot> items) {
        for (ItemSnapshot item : items) {
            AssignmentQuestion relation = new AssignmentQuestion();
            relation.setAssignmentId(assignmentId);
            relation.setQuestionId(item.questionId());
            relation.setSeq(item.seq());
            relation.setScore(item.score());
            assignmentQuestionMapper.insert(relation);
        }
    }

    private List<AssignmentQuestionView> itemsOf(Long assignmentId, boolean withAnswer) {
        List<AssignmentQuestion> relations = assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, assignmentId)
                        .orderByAsc(AssignmentQuestion::getSeq));
        if (relations.isEmpty()) {
            return List.of();
        }
        Map<Long, Question> questions = questionMapper
                .selectBatchIds(relations.stream().map(AssignmentQuestion::getQuestionId).toList())
                .stream().collect(Collectors.toMap(Question::getId, Function.identity()));
        return relations.stream()
                .map(relation -> {
                    Question question = questions.get(relation.getQuestionId());
                    return new AssignmentQuestionView(relation.getQuestionId(), relation.getSeq(),
                            relation.getScore(),
                            question == null ? null : question.getQuestionType(),
                            question == null ? null : question.getStem(),
                            parseOptions(question == null ? null : question.getOptionsJson()),
                            question == null ? null : question.getDifficulty(),
                            withAnswer && question != null ? question.getAnswer() : null);
                })
                .toList();
    }

    private List<Long> questionIdsOf(Long assignmentId) {
        return assignmentQuestionMapper.selectList(new LambdaQueryWrapper<AssignmentQuestion>()
                        .eq(AssignmentQuestion::getAssignmentId, assignmentId))
                .stream()
                .map(AssignmentQuestion::getQuestionId)
                .toList();
    }

    private Map<Long, Long> countQuestions(List<Long> assignmentIds) {
        Map<Long, Long> counts = new HashMap<>();
        for (AssignmentQuestion relation : assignmentQuestionMapper.selectList(
                new LambdaQueryWrapper<AssignmentQuestion>().in(AssignmentQuestion::getAssignmentId, assignmentIds))) {
            counts.merge(relation.getAssignmentId(), 1L, Long::sum);
        }
        return counts;
    }

    private Map<Long, Long> countSubmissions(List<Long> assignmentIds) {
        Map<Long, Long> counts = new HashMap<>();
        for (Submission submission : submissionMapper.selectList(
                new LambdaQueryWrapper<Submission>().in(Submission::getAssignmentId, assignmentIds))) {
            counts.merge(submission.getAssignmentId(), 1L, Long::sum);
        }
        return counts;
    }

    private Map<Long, String> classNames(List<Long> classIds) {
        if (classIds.isEmpty()) {
            return Map.of();
        }
        return schoolClassMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(SchoolClass::getId, SchoolClass::getName));
    }

    private String className(Long classId) {
        SchoolClass schoolClass = classId == null ? null : schoolClassMapper.selectById(classId);
        return schoolClass == null ? null : schoolClass.getName();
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

    private record ItemSnapshot(Long questionId, Integer seq, BigDecimal score) {
    }
}
