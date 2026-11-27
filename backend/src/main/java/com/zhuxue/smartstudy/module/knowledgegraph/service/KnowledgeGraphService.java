package com.zhuxue.smartstudy.module.knowledgegraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhuxue.smartstudy.ai.gateway.AiGateway;
import com.zhuxue.smartstudy.ai.gateway.AiScene;
import com.zhuxue.smartstudy.ai.gateway.LlmModelRouter;
import com.zhuxue.smartstudy.ai.gateway.LlmResult;
import com.zhuxue.smartstudy.ai.guard.AiInputGuard;
import com.zhuxue.smartstudy.ai.guard.AiSecurityTrace;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.common.error.BusinessException;
import com.zhuxue.smartstudy.common.error.ErrorCode;
import com.zhuxue.smartstudy.module.security.service.AiSecurityTraceService;
import com.zhuxue.smartstudy.module.security.service.SecurityEventService;
import com.zhuxue.smartstudy.infra.storage.entity.FileRecord;
import com.zhuxue.smartstudy.infra.storage.service.FileStorageService;
import com.zhuxue.smartstudy.module.assignment.service.ClassScopeGuard;
import com.zhuxue.smartstudy.module.grading.entity.AnswerRecord;
import com.zhuxue.smartstudy.module.grading.mapper.AnswerRecordMapper;
import com.zhuxue.smartstudy.module.knowledge.entity.Knowledge;
import com.zhuxue.smartstudy.module.knowledge.mapper.KnowledgeMapper;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.FilePayload;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.HotKnowledgeItem;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlan;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlanRequest;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlanView;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphStatusResponse;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphTaskCreateRequest;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphTaskView;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.StudentKnowledgeGraphDetailView;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.StudentKnowledgeGraphItem;
import com.zhuxue.smartstudy.module.knowledgegraph.entity.KnowledgeGraphImage;
import com.zhuxue.smartstudy.module.knowledgegraph.entity.KnowledgeGraphTask;
import com.zhuxue.smartstudy.module.knowledgegraph.mapper.KnowledgeGraphImageMapper;
import com.zhuxue.smartstudy.module.knowledgegraph.mapper.KnowledgeGraphStatsMapper;
import com.zhuxue.smartstudy.module.knowledgegraph.mapper.KnowledgeGraphTaskMapper;
import com.zhuxue.smartstudy.module.llmmodel.dto.LlmModelOption;
import com.zhuxue.smartstudy.module.llmmodel.entity.LlmModel;
import com.zhuxue.smartstudy.module.llmmodel.mapper.LlmModelMapper;
import com.zhuxue.smartstudy.module.question.entity.Question;
import com.zhuxue.smartstudy.module.question.mapper.QuestionMapper;
import com.zhuxue.smartstudy.module.schoolclass.entity.SchoolClass;
import com.zhuxue.smartstudy.module.schoolclass.mapper.SchoolClassMapper;
import com.zhuxue.smartstudy.module.schoolclass.mapper.ClassMemberMapper;
import com.zhuxue.smartstudy.module.schoolclass.entity.ClassMember;
import com.zhuxue.smartstudy.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * AI 知识图解（V2.11 M5）。
 * 第一步：模块配置状态、任务创建（仅写入教师真实选择）、任务查询。
 * 第二步：班级高频错题统计、内容方案生成与教师确认、逐张图片生成（真实图像模型）、
 * PDF 自动合成、教师下发与学生查看、资源代理下载（供应商临时 URL 不暴露给前端）。
 */
@Service
public class KnowledgeGraphService {

    private final KnowledgeGraphTaskMapper taskMapper;
    private final KnowledgeGraphImageMapper imageMapper;
    private final KnowledgeGraphStatsMapper statsMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final LlmModelMapper llmModelMapper;
    private final SchoolClassMapper schoolClassMapper;
    private final ClassMemberMapper classMemberMapper;
    private final ClassScopeGuard classScopeGuard;
    private final AiGateway aiGateway;
    private final LlmModelRouter llmModelRouter;
    private final AnswerRecordMapper answerRecordMapper;
    private final QuestionMapper questionMapper;
    private final FileStorageService fileStorageService;
    private final KnowledgeGraphPdfService pdfService;
    private final KnowledgeGraphGenerationRunner generationRunner;
    private final ObjectMapper objectMapper;
    private final AiInputGuard aiInputGuard;
    private final AiSecurityTraceService securityTraceService;
    private final SecurityEventService securityEventService;

    /** 任务级检查节点定义 */
    private static final List<AiSecurityTraceService.NodeDef> TASK_NODES = List.of(
            new AiSecurityTraceService.NodeDef("AUTH", "班级与资源权限检查"),
            new AiSecurityTraceService.NodeDef("INPUT", "方案输入检查"),
            new AiSecurityTraceService.NodeDef("OUTPUT", "方案结果校验"),
            new AiSecurityTraceService.NodeDef("PUBLISH", "下发前复核"));

    /** 单张图片检查节点定义（Runner 使用同一组编码） */
    public static final List<AiSecurityTraceService.NodeDef> IMAGE_NODES = List.of(
            new AiSecurityTraceService.NodeDef("IMAGE_PROMPT", "图像提示词检查"),
            new AiSecurityTraceService.NodeDef("AI_CALL", "图片模型调用"),
            new AiSecurityTraceService.NodeDef("IMAGE_FILE", "图片文件校验"));

    public KnowledgeGraphService(KnowledgeGraphTaskMapper taskMapper,
                                 KnowledgeGraphImageMapper imageMapper,
                                 KnowledgeGraphStatsMapper statsMapper,
                                 KnowledgeMapper knowledgeMapper,
                                 LlmModelMapper llmModelMapper,
                                 SchoolClassMapper schoolClassMapper,
                                 ClassMemberMapper classMemberMapper,
                                 ClassScopeGuard classScopeGuard,
                                 AiGateway aiGateway,
                                 LlmModelRouter llmModelRouter,
                                 AnswerRecordMapper answerRecordMapper,
                                 QuestionMapper questionMapper,
                                 FileStorageService fileStorageService,
                                 KnowledgeGraphPdfService pdfService,
                                 KnowledgeGraphGenerationRunner generationRunner,
                                 ObjectMapper objectMapper,
                                 AiInputGuard aiInputGuard,
                                 AiSecurityTraceService securityTraceService,
                                 SecurityEventService securityEventService) {
        this.taskMapper = taskMapper;
        this.imageMapper = imageMapper;
        this.statsMapper = statsMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.llmModelMapper = llmModelMapper;
        this.schoolClassMapper = schoolClassMapper;
        this.classMemberMapper = classMemberMapper;
        this.classScopeGuard = classScopeGuard;
        this.aiGateway = aiGateway;
        this.llmModelRouter = llmModelRouter;
        this.answerRecordMapper = answerRecordMapper;
        this.questionMapper = questionMapper;
        this.fileStorageService = fileStorageService;
        this.pdfService = pdfService;
        this.generationRunner = generationRunner;
        this.objectMapper = objectMapper;
        this.aiInputGuard = aiInputGuard;
        this.securityTraceService = securityTraceService;
        this.securityEventService = securityEventService;
    }

    // ---------- 配置状态 ----------

    /**
     * 模块配置状态：区分内容规划（文本）与图像生成两类能力。
     * 图像模型只认 IMAGE 场景——文本对话接口不能被当作图像生成接口。
     * 第二步起图片生成能力已实现：配置了 IMAGE 模型即为就绪。
     */
    public KnowledgeGraphStatusResponse status() {
        // 内容规划模型：启用中的文本类模型（非 IMAGE/VIDEO 场景）
        List<LlmModelOption> plannerOptions = llmModelMapper.selectList(
                        new LambdaQueryWrapper<LlmModel>()
                                .eq(LlmModel::getEnabled, 1)
                                .notIn(LlmModel::getScene,
                                        AiScene.IMAGE.getCode(), AiScene.VIDEO.getCode())
                                .orderByDesc(LlmModel::getIsDefault)
                                .orderByAsc(LlmModel::getId))
                .stream().map(this::toOption).toList();
        // 图像生成模型：仅 IMAGE 场景（密钥不返回，教师只看到名称与配置 ID）
        List<LlmModelOption> imageOptions = llmModelMapper.selectList(
                        new LambdaQueryWrapper<LlmModel>()
                                .eq(LlmModel::getEnabled, 1)
                                .eq(LlmModel::getScene, AiScene.IMAGE.getCode())
                                .orderByDesc(LlmModel::getIsDefault)
                                .orderByAsc(LlmModel::getId))
                .stream().map(this::toOption).toList();
        String blockedReason = imageOptions.isEmpty()
                ? KnowledgeGraphStatusResponse.NOT_CONFIGURED_REASON : null;
        return new KnowledgeGraphStatusResponse(
                !plannerOptions.isEmpty(), plannerOptions,
                !imageOptions.isEmpty(), imageOptions,
                !imageOptions.isEmpty(), blockedReason);
    }

    // ---------- 班级高频错题 ----------

    /**
     * 班级高频错题知识点统计（教师选择知识点的数据来源）。
     */
    public List<HotKnowledgeItem> hotKnowledge(Long classId, int limit) {
        classScopeGuard.requireTeacherInClass(classId, null);
        List<Map<String, Object>> rows = statsMapper.selectHotKnowledge(classId, Math.min(Math.max(limit, 1), 20));
        List<HotKnowledgeItem> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long knowledgeId = ((Number) row.get("knowledgeId")).longValue();
            Long wrongCount = ((Number) row.get("wrongCount")).longValue();
            Knowledge knowledge = knowledgeMapper.selectById(knowledgeId);
            items.add(new HotKnowledgeItem(knowledgeId,
                    knowledge == null ? "知识点#" + knowledgeId : knowledge.getName(),
                    wrongCount));
        }
        return items;
    }

    // ---------- 任务 ----------

    /** 创建图解任务：仅写入教师真实选择，状态 PLANNING，不产生任何生成结果 */
    @Transactional
    public Long create(KnowledgeGraphTaskCreateRequest request) {
        // 班级权限：教师必须任课该班（防止伪造班级 ID）
        classScopeGuard.requireTeacherInClass(request.classId(), null);
        // 知识点归属校验
        List<Knowledge> knowledges = knowledgeMapper.selectBatchIds(request.knowledgeIds());
        if (knowledges.size() != request.knowledgeIds().size()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "存在无效的知识点，请重新选择");
        }
        // 模型能力与状态校验
        if (request.contentModelId() != null) {
            requireTextModel(request.contentModelId());
        }
        if (request.imageModelId() != null) {
            requireImageModel(request.imageModelId());
        }
        KnowledgeGraphTask task = new KnowledgeGraphTask();
        task.setClassId(request.classId());
        task.setTeacherId(SecurityUtils.currentUserId());
        task.setTitle(request.title().trim());
        task.setKnowledgeIds(joinIds(request.knowledgeIds()));
        // 来源高频错题：自动记录该班所选知识点下的答错作答 ID（最多 40 条）
        List<Long> wrongAnswerIds = statsMapper.selectWrongAnswerIds(request.classId(), request.knowledgeIds());
        if (!wrongAnswerIds.isEmpty()) {
            String joined = wrongAnswerIds.stream().map(String::valueOf).collect(Collectors.joining(","));
            task.setSourceAnswerIds(joined.length() > 512 ? joined.substring(0, 512) : joined);
        }
        task.setContentModelId(request.contentModelId());
        task.setImageModelId(request.imageModelId());
        task.setPlanVersion(0);
        task.setPlannedImageCount(0);
        task.setDoneImageCount(0);
        task.setStatus("PLANNING");
        task.setPublishStatus("DRAFT");
        taskMapper.insert(task);
        // 真实检查节点：先置「待检查」，再记录已真实完成的班级/知识点权限校验
        securityTraceService.initNodes(AiSecurityTraceService.SCENE_KG_PLAN,
                AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), 0, TASK_NODES);
        recordTaskNode(task.getId(), "AUTH", "班级与资源权限检查", AiSecurityTrace.Status.PASS,
                null, "教师任课关系、知识点归属校验通过", null);
        return task.getId();
    }

    /** 任务列表（教师本人创建的任务） */
    public PageResult<KnowledgeGraphTaskView> page(int page, int size) {
        Long teacherId = SecurityUtils.currentUserId();
        Long total = taskMapper.selectCount(new LambdaQueryWrapper<KnowledgeGraphTask>()
                .eq(KnowledgeGraphTask::getTeacherId, teacherId));
        List<KnowledgeGraphTaskView> list = total == 0 ? List.of() :
                taskMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphTask>()
                                .eq(KnowledgeGraphTask::getTeacherId, teacherId)
                                .orderByDesc(KnowledgeGraphTask::getId)
                                .last("LIMIT " + (page - 1) * size + "," + size))
                        .stream().map(this::toView).toList();
        return new PageResult<>(list, total, page, size);
    }

    /** 任务详情（含逐张图片结果与内容方案） */
    public KnowledgeGraphTaskView view(Long id) {
        KnowledgeGraphTask task = requireOwnedTask(id);
        return toView(task);
    }

    // ---------- 内容方案 ----------

    /**
     * 生成内容方案（真实调用内容规划模型，DeepSeek 等）。
     * 允许在 PLANNED/PARTIAL/FAILED/COMPLETED 状态重新生成（覆盖旧方案，需重新确认）。
     */
    public KnowledgeGraphPlanView generatePlan(Long taskId, KnowledgeGraphPlanRequest request) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.pass("AUTH", "班级与资源权限检查", "任务归属与班级任课关系校验通过");
            if ("GENERATING".equals(task.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "图片生成中，请等待完成后再重新生成方案");
            }
            if ("PUBLISHED".equals(task.getPublishStatus())) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "已下发的任务不能重新生成方案");
            }
            // 模型解析：显式选择 > 任务已选 > 默认路由；不允许落到演示模式（不得伪造方案内容）
            Long modelId = request.modelId() != null ? request.modelId() : task.getContentModelId();
            if (modelId != null) {
                requireTextModel(modelId);
            } else if (llmModelRouter.resolve(AiScene.GENERAL, null) == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "内容规划模型未配置，请先在任务中选择或联系管理员配置");
            }
            int imageCount = request.imageCount() == null ? 6 : request.imageCount();
            if (imageCount < 3 || imageCount > 8) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "图片数量必须在 3-8 张之间");
            }
            // 真实调用（同步，模型响应通常数秒）；输入字段由网关逐项检查
            LlmResult result = aiGateway.generateKnowledgeGraphPlan(
                    task.getTitle(), resolveKnowledgeNames(task), buildWrongSummary(task), imageCount, modelId);
            if (result.content() == null || result.content().startsWith("[DEMO-MODE]")) {
                // 兜底：不应出现（前置已校验配置），出现即如实报错，不用演示数据冒充
                throw new BusinessException(ErrorCode.INTERNAL, "内容规划模型不可用（演示模式），请联系管理员检查模型配置");
            }
            KnowledgeGraphPlan plan;
            try {
                plan = KnowledgeGraphPlan.parse(objectMapper, result.content());
            } catch (IllegalArgumentException e) {
                throw planOutputInvalid("内容方案解析失败，请重试");
            }
            validatePlan(plan, imageCount);
            AiSecurityTrace.pass("OUTPUT", "方案结果校验",
                    "页数、标题与图像提示词结构完整（共 " + plan.pages().size() + " 页）");
            // 规范化后落库：seq 重排、方案版本递增、需重新确认
            for (int i = 0; i < plan.pages().size(); i++) {
                KnowledgeGraphPlan.PlanPage raw = plan.pages().get(i);
                plan.pages().set(i, new KnowledgeGraphPlan.PlanPage(i + 1, raw.title(), raw.explain(), raw.imagePrompt()));
            }
            task.setContentPlan(writePlanJson(plan));
            task.setPlanVersion(task.getPlanVersion() == null ? 1 : task.getPlanVersion() + 1);
            task.setPlanConfirmedAt(null);
            task.setConfirmedPlanVersion(null);
            task.setStatus("PLANNED");
            task.setErrorMsg(null);
            if (modelId != null) {
                task.setContentModelId(modelId);
            }
            taskMapper.updateById(task);
            return new KnowledgeGraphPlanView(plan.title(), plan.overview(), task.getPlanVersion(), false, plan.pages());
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_PLAN,
                    AiSecurityTraceService.SUBJECT_KG_TASK, taskId, trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /** 教师确认方案：锁定 planned_image_count 与当前方案版本（生成/重试时核对） */
    @Transactional
    public void confirmPlan(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        if (task.getContentPlan() == null || task.getContentPlan().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "尚未生成内容方案");
        }
        if (task.getPlanConfirmedAt() != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "方案已确认，如需调整请重新生成方案");
        }
        if (task.getPlanVersion() == null || task.getPlanVersion() <= 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "方案版本缺失，请重新生成方案");
        }
        KnowledgeGraphPlan plan = KnowledgeGraphPlan.parse(objectMapper, task.getContentPlan());
        task.setPlanConfirmedAt(java.time.LocalDateTime.now());
        task.setConfirmedPlanVersion(task.getPlanVersion());
        task.setPlannedImageCount(plan.pages().size());
        taskMapper.updateById(task);
    }

    // ---------- 图片生成 ----------

    /** 启动图片生成（事务提交后触发异步 Runner，串行逐张真实生成） */
    @Transactional
    public void startGeneration(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.pass("AUTH", "班级与资源权限检查", "任务归属校验通过");
            if ("GENERATING".equals(task.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "图片正在生成中，请稍候");
            }
            if ("PUBLISHED".equals(task.getPublishStatus())) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "已下发的任务不能重新生成图片");
            }
            if (task.getPlanConfirmedAt() == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "请先确认内容方案再生成图片");
            }
            // 方案版本核对：确认后若方案被重新生成，版本号会变化，必须重新确认
            if (task.getConfirmedPlanVersion() == null
                    || task.getPlanVersion() == null
                    || !task.getConfirmedPlanVersion().equals(task.getPlanVersion())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "方案版本已变化，请重新确认方案后再生成图片");
            }
            if (task.getImageModelId() == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "任务未指定图像生成模型");
            }
            requireImageModel(task.getImageModelId());
            KnowledgeGraphPlan plan = KnowledgeGraphPlan.parse(objectMapper, task.getContentPlan());
            if (plan == null || plan.pages() == null || plan.pages().isEmpty()) {
                throw planOutputInvalid("内容方案缺少页面内容，请重新生成方案");
            }
            if (task.getPlannedImageCount() != null && plan.pages().size() != task.getPlannedImageCount()) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "方案页数与确认时不一致，请重新确认方案");
            }
            // 关键顺序：先完成全部提示词检查，再清理旧图片/PDF；被拦截的请求不影响已有成果
            for (KnowledgeGraphPlan.PlanPage page : plan.pages()) {
                aiInputGuard.checkImagePrompt(page.imagePrompt());
            }
            AiSecurityTrace.pass("IMAGE_PROMPT", "图像提示词检查",
                    "全部 " + plan.pages().size() + " 张提示词通过检查，未发起被拦截的图片调用");
            // 检查全部通过后才清理旧图片与旧 PDF（重新生成场景），避免孤儿文件
            deleteTaskAssets(task);
            // 写入本次待生成图片行（PENDING，prompt 来自确认方案，记录方案版本）
            for (KnowledgeGraphPlan.PlanPage page : plan.pages()) {
                KnowledgeGraphImage image = new KnowledgeGraphImage();
                image.setTaskId(task.getId());
                image.setSeq(page.seq());
                image.setStatus("PENDING");
                image.setPrompt(page.imagePrompt());
                image.setPlanVersion(task.getPlanVersion());
                imageMapper.insert(image);
                securityTraceService.initNodes(AiSecurityTraceService.SCENE_KG_IMAGE,
                        AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), page.seq(), IMAGE_NODES);
            }
            task.setStatus("GENERATING");
            task.setDoneImageCount(0);
            task.setPlannedImageCount(plan.pages().size());
            task.setErrorMsg(null);
            task.setPdfUrl(null);
            taskMapper.updateById(task);
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_PLAN,
                    AiSecurityTraceService.SUBJECT_KG_TASK, taskId, trace.snapshot());
            AiSecurityTrace.close(trace);
        }
        // 事务提交后再触发异步 Runner（与 M4.5 相同的竞态修复模式）
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                generationRunner.executeTask(task.getId());
            }
        });
    }

    /** 单张失败图片重试 */
    @Transactional
    public void retryImage(Long taskId, Long imageId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        if ("PUBLISHED".equals(task.getPublishStatus())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "已下发的任务不能重试图片");
        }
        if ("GENERATING".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "图片正在生成中，请稍候");
        }
        KnowledgeGraphImage image = imageMapper.selectById(imageId);
        if (image == null || !task.getId().equals(image.getTaskId())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "图片记录不属于该图解任务");
        }
        if (!"FAILED".equals(image.getStatus())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "仅失败的图片可以重试");
        }
        // 版本核对：图片提示词必须来自当前已确认的方案版本
        if (task.getConfirmedPlanVersion() == null
                || image.getPlanVersion() == null
                || !task.getConfirmedPlanVersion().equals(image.getPlanVersion())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "图片提示词版本与已确认方案不一致，请重新确认方案");
        }
        // 重试前同样先做提示词检查：不通过时保持图片原状态，不发起调用
        AiSecurityTrace trace = AiSecurityTrace.open(image.getSeq());
        try {
            aiInputGuard.checkImagePrompt(image.getPrompt());
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_IMAGE,
                    AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), trace.snapshot());
            AiSecurityTrace.close(trace);
        }
        securityTraceService.resetItem(AiSecurityTraceService.SCENE_KG_IMAGE,
                AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), image.getSeq());
        securityTraceService.initNodes(AiSecurityTraceService.SCENE_KG_IMAGE,
                AiSecurityTraceService.SUBJECT_KG_TASK, task.getId(), image.getSeq(), IMAGE_NODES);
        image.setStatus("PENDING");
        image.setErrorMsg(null);
        imageMapper.updateById(image);
        task.setStatus("GENERATING");
        task.setErrorMsg(null);
        taskMapper.updateById(task);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                generationRunner.executeTask(task.getId());
            }
        });
    }

    /** 图片全部完成后重试 PDF 合成（仅图片已全部生成、PDF 失败的场景） */
    @Transactional
    public void retryPdf(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        if ("PUBLISHED".equals(task.getPublishStatus())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "已下发的任务不能重新合成 PDF");
        }
        if ("GENERATING".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "图片正在生成中，请稍候");
        }
        List<KnowledgeGraphImage> images = taskImages(task.getId());
        if (images.isEmpty() || images.stream().anyMatch(i -> !"DONE".equals(i.getStatus()))) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "图片尚未全部生成完成，无法合成 PDF");
        }
        // 版本核对：只允许用当前已确认方案的图片合成 PDF
        boolean versionMismatch = images.stream().anyMatch(i -> task.getConfirmedPlanVersion() == null
                || i.getPlanVersion() == null
                || !task.getConfirmedPlanVersion().equals(i.getPlanVersion()));
        if (versionMismatch) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "图片与已确认方案版本不一致，请重新确认方案");
        }
        composeAndAttachPdf(task, images);
    }

    /**
     * 教师下发：下发前再次核对目标班级权限、任务归属、方案版本、图片状态与 PDF 归属/类型。
     * 校验失败时下发操作在下发生效前终止。
     */
    @Transactional
    public void publish(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.pass("AUTH", "班级与资源权限检查", "任务归属校验通过");
            if ("PUBLISHED".equals(task.getPublishStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "任务已下发");
            }
            // 班级权限：教师必须仍任课该班（不能通过替换 taskId 下发到其他班级）
            try {
                classScopeGuard.requireTeacherInClass(task.getClassId(), task.getTeacherId());
            } catch (BusinessException e) {
                throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "当前账号无权向该班级下发图解");
            }
            if (!"COMPLETED".equals(task.getStatus()) || task.getPdfUrl() == null || task.getPdfUrl().isBlank()) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "图片尚未全部生成完成，不能下发");
            }
            if (task.getConfirmedPlanVersion() == null || task.getPlanVersion() == null
                    || !task.getConfirmedPlanVersion().equals(task.getPlanVersion())) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "方案版本已变化，请重新确认后再下发");
            }
            List<KnowledgeGraphImage> images = taskImages(task.getId());
            if (images.isEmpty() || images.size() != (task.getPlannedImageCount() == null ? -1 : task.getPlannedImageCount())
                    || images.stream().anyMatch(i -> !"DONE".equals(i.getStatus())
                    || i.getPlanVersion() == null
                    || !i.getPlanVersion().equals(task.getConfirmedPlanVersion()))) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE, "图片与已确认方案不一致或尚未全部完成，不能下发");
            }
            // PDF 资源归属与类型校验：必须是本任务教师生成的真实 PDF 文件
            requireOwnedPdf(task);
            AiSecurityTrace.pass("PUBLISH", "下发前复核",
                    "班级权限、方案版本、图片状态与 PDF 归属均校验通过");
            task.setPublishStatus("PUBLISHED");
            taskMapper.updateById(task);
        } finally {
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_PLAN,
                    AiSecurityTraceService.SUBJECT_KG_TASK, taskId, trace.snapshot());
            AiSecurityTrace.close(trace);
        }
    }

    /** PDF 文件归属与类型校验（防止替换 pdfUrl 指向他人资源） */
    private void requireOwnedPdf(KnowledgeGraphTask task) {
        if (task.getPdfUrl() == null || !task.getPdfUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "PDF 资源引用无效，已拒绝下发");
        }
        FileRecord record;
        try {
            record = fileStorageService.findRecordById(Long.parseLong(task.getPdfUrl().substring(3)));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "PDF 资源不存在或不属于当前账号");
        }
        if (record == null
                || !"application/pdf".equalsIgnoreCase(record.getMimeType())
                || !"knowledgegraph".equals(record.getBizType())
                || !task.getTeacherId().equals(record.getUploaderId())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "PDF 资源归属校验失败，已拒绝下发");
        }
    }

    /** 删除图解任务（仅创建教师；生成中不可删；一并清理图片行、PDF 与存储文件） */
    @Transactional
    public void deleteTask(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        if ("GENERATING".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "图片正在生成中，无法删除，请稍后再试");
        }
        deleteTaskAssets(task);
        taskMapper.deleteById(task.getId());
    }

    // ---------- 学生端 ----------

    /** 学生端知识图解列表（仅本班已下发任务） */
    public PageResult<StudentKnowledgeGraphItem> studentPage(int page, int size) {
        Long studentId = SecurityUtils.currentUserId();
        List<Long> classIds = classMemberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                        .eq(ClassMember::getUserId, studentId))
                .stream().map(ClassMember::getClassId).toList();
        if (classIds.isEmpty()) {
            return new PageResult<>(List.of(), 0L, page, size);
        }
        Long total = taskMapper.selectCount(new LambdaQueryWrapper<KnowledgeGraphTask>()
                .in(KnowledgeGraphTask::getClassId, classIds)
                .eq(KnowledgeGraphTask::getPublishStatus, "PUBLISHED"));
        List<StudentKnowledgeGraphItem> list = total == 0 ? List.of() :
                taskMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphTask>()
                                .in(KnowledgeGraphTask::getClassId, classIds)
                                .eq(KnowledgeGraphTask::getPublishStatus, "PUBLISHED")
                                .orderByDesc(KnowledgeGraphTask::getId)
                                .last("LIMIT " + (page - 1) * size + "," + size))
                        .stream().map(this::toStudentItem).toList();
        return new PageResult<>(list, total, page, size);
    }

    /** 学生端详情（仅已下发 + 本班学生） */
    public StudentKnowledgeGraphDetailView studentView(Long taskId) {
        KnowledgeGraphTask task = requireStudentAccessibleTask(taskId);
        KnowledgeGraphPlan plan = KnowledgeGraphPlan.parse(objectMapper, task.getContentPlan());
        List<StudentKnowledgeGraphDetailView.StudentPage> pages = new ArrayList<>();
        for (KnowledgeGraphImage image : taskImages(task.getId())) {
            if (!"DONE".equals(image.getStatus()) || image.getImageUrl() == null) {
                continue;
            }
            KnowledgeGraphPlan.PlanPage page = plan == null || plan.pages() == null ? null : plan.pages().stream()
                    .filter(p -> p.seq() != null && p.seq().equals(image.getSeq()))
                    .findFirst().orElse(null);
            pages.add(new StudentKnowledgeGraphDetailView.StudentPage(
                    image.getSeq(),
                    page == null ? "" : page.title(),
                    page == null ? "" : page.explain(),
                    image.getId()));
        }
        return new StudentKnowledgeGraphDetailView(
                task.getId(), task.getTitle(), plan == null ? "" : plan.overview(),
                className(task.getClassId()), resolveKnowledgeNames(task),
                task.getPdfUrl() != null && !task.getPdfUrl().isBlank(), pages);
    }

    // ---------- 资源代理（供应商临时 URL 不暴露给前端） ----------

    /** 教师查看任务图片文件：对象级校验（图片属于本任务、已生成、文件引用有效） */
    public FilePayload teacherImageFile(Long imageId) {
        KnowledgeGraphImage image = imageMapper.selectById(imageId);
        if (image == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图片记录不存在");
        }
        requireOwnedTask(image.getTaskId());
        if (!"DONE".equals(image.getStatus())
                || image.getImageUrl() == null || !image.getImageUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "该图片尚未生成完成，无法下载");
        }
        return toPayload(image, "kg-image");
    }

    /** 教师下载任务 PDF */
    public FilePayload teacherPdf(Long taskId) {
        KnowledgeGraphTask task = requireOwnedTask(taskId);
        // 下载前同样校验 PDF 归属与类型，防止替换资源 ID 读取他人文件
        requireOwnedPdf(task);
        return pdfPayload(task);
    }

    /** 学生查看图片文件（仅已下发且本班） */
    public FilePayload studentImageFile(Long imageId) {
        KnowledgeGraphImage image = imageMapper.selectById(imageId);
        if (image == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图片记录不存在");
        }
        requireStudentAccessibleTask(image.getTaskId());
        if (!"DONE".equals(image.getStatus())
                || image.getImageUrl() == null || !image.getImageUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "该图片不可访问");
        }
        return toPayload(image, "kg-image");
    }

    /** 学生下载 PDF（仅已下发且本班） */
    public FilePayload studentPdf(Long taskId) {
        KnowledgeGraphTask task = requireStudentAccessibleTask(taskId);
        return pdfPayload(task);
    }

    // ---------- 内部 ----------

    private KnowledgeGraphTask requireOwnedTask(Long id) {
        KnowledgeGraphTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图解任务不存在");
        }
        if (!task.getTeacherId().equals(SecurityUtils.currentUserId())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "该图解任务不属于当前账号");
        }
        return task;
    }

    /** 学生可访问的任务：必须已下发且学生在该班 */
    private KnowledgeGraphTask requireStudentAccessibleTask(Long taskId) {
        KnowledgeGraphTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图解任务不存在");
        }
        if (!"PUBLISHED".equals(task.getPublishStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "图解任务不存在");
        }
        Long studentId = SecurityUtils.currentUserId();
        Long memberCount = classMemberMapper.selectCount(new LambdaQueryWrapper<ClassMember>()
                .eq(ClassMember::getClassId, task.getClassId())
                .eq(ClassMember::getUserId, studentId));
        if (memberCount == null || memberCount == 0) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅本班学生可查看");
        }
        return task;
    }

    /** 内容规划模型必须启用且为文本类场景（不能选用 IMAGE/VIDEO 场景做文本规划） */
    private void requireTextModel(Long modelId) {
        LlmModel model = llmModelMapper.selectById(modelId);
        if (model == null || model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "内容规划模型不存在或已停用");
        }
        if (AiScene.IMAGE.getCode().equals(model.getScene())
                || AiScene.VIDEO.getCode().equals(model.getScene())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "内容规划需选用文本类模型，图像/视频场景模型不适用");
        }
    }

    /** 图像生成模型必须启用且为 IMAGE 场景（文本对话接口不能被当作图像生成接口） */
    private void requireImageModel(Long modelId) {
        LlmModel model = llmModelMapper.selectById(modelId);
        if (model == null || model.getEnabled() == null || model.getEnabled() != 1
                || !AiScene.IMAGE.getCode().equals(model.getScene())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "图像生成模型不存在、已停用或场景不适用（需 IMAGE 场景模型）");
        }
    }

    private void validatePlan(KnowledgeGraphPlan plan, int expectedCount) {
        if (plan == null || plan.pages() == null || plan.pages().isEmpty()) {
            throw planOutputInvalid("内容方案缺少页面内容，请重试");
        }
        if (plan.pages().size() != expectedCount) {
            throw planOutputInvalid("内容方案页数（" + plan.pages().size() + "）与要求（"
                    + expectedCount + "）不符，请重试");
        }
        for (KnowledgeGraphPlan.PlanPage page : plan.pages()) {
            if (page.imagePrompt() == null || page.imagePrompt().isBlank()) {
                throw planOutputInvalid("内容方案存在缺少图像提示词的页面，请重试");
            }
        }
    }

    /** 方案输出不合法：记录真实事件与检查结论，结果不采用 */
    private BusinessException planOutputInvalid(String message) {
        Long eventId = securityEventService.record(SecurityEventService.MODULE_MODEL,
                "AI_OUTPUT_INVALID", "AI_OUTPUT_KG_PLAN_INVALID", "MEDIUM", "MANUAL", "REVIEW",
                "KG_TASK", null, message);
        AiSecurityTrace.review("OUTPUT", "方案结果校验", "AI_OUTPUT_KG_PLAN_INVALID", message);
        return new BusinessException(ErrorCode.AI_OUTPUT_INVALID, message).withEventId(eventId);
    }

    /** 记录一个任务级检查节点（真实执行结果） */
    private void recordTaskNode(Long taskId, String code, String name, AiSecurityTrace.Status status,
                                String ruleCode, String summary, Long eventId) {
        AiSecurityTrace trace = AiSecurityTrace.open(0);
        try {
            AiSecurityTrace.record(code, name, status, ruleCode, summary, eventId, 0);
            securityTraceService.saveTrace(AiSecurityTraceService.SCENE_KG_PLAN,
                    AiSecurityTraceService.SUBJECT_KG_TASK, taskId, trace.snapshot());
        } finally {
            AiSecurityTrace.close(trace);
        }
    }

    /**
     * 组装班级错题汇总（供内容规划模型理解班级薄弱点）。
     * 只发送班级级汇总与题干，不拼入学生姓名、学号、逐人作答或单条得分。
     */
    private String buildWrongSummary(KnowledgeGraphTask task) {
        List<Long> answerIds = splitIds(task.getSourceAnswerIds());
        if (answerIds.isEmpty()) {
            return "暂无该班错题统计，请基于知识点本身设计。";
        }
        List<AnswerRecord> records = answerRecordMapper.selectBatchIds(answerIds);
        java.util.LinkedHashSet<String> stems = new java.util.LinkedHashSet<>();
        for (AnswerRecord record : records) {
            if (stems.size() >= 5) {
                break;
            }
            Question question = questionMapper.selectById(record.getQuestionId());
            if (question == null || question.getStem() == null) {
                continue;
            }
            String stem = question.getStem().replace("\n", " ").trim();
            if (stem.length() > 60) {
                stem = stem.substring(0, 60) + "...";
            }
            stems.add(stem);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("班级错题汇总（仅汇总题干与数量，不含学生姓名、学号、逐人作答）：\n");
        sb.append("近期错题作答共 ").append(records.size()).append(" 条。\n");
        if (!stems.isEmpty()) {
            sb.append("典型题干：\n");
            int index = 1;
            for (String stem : stems) {
                sb.append(index++).append(". ").append(stem).append('\n');
            }
        }
        return sb.toString().stripTrailing();
    }

    /** PDF 合成并挂到任务（retryPdf 与 Runner 共用语义，这里供显式重试调用） */
    private void composeAndAttachPdf(KnowledgeGraphTask task, List<KnowledgeGraphImage> images) {
        KnowledgeGraphPlan plan = KnowledgeGraphPlan.parse(objectMapper, task.getContentPlan());
        List<KnowledgeGraphPdfService.PageContent> pages = new ArrayList<>();
        for (KnowledgeGraphImage image : images) {
            KnowledgeGraphPlan.PlanPage page = plan == null || plan.pages() == null ? null : plan.pages().stream()
                    .filter(p -> p.seq() != null && p.seq().equals(image.getSeq()))
                    .findFirst().orElse(null);
            pages.add(new KnowledgeGraphPdfService.PageContent(image.getSeq(),
                    page == null ? "" : page.title(), page == null ? "" : page.explain(),
                    readImageBytes(image)));
        }
        byte[] pdf = pdfService.compose(task.getTitle(), resolveKnowledgeNames(task),
                plan == null ? "" : plan.overview(), pages);
        FileRecord record = fileStorageService.storePermanent(pdf,
                "knowledge-graph-" + task.getId() + ".pdf", "application/pdf",
                "knowledgegraph", task.getTeacherId());
        task.setPdfUrl("fr:" + record.getId());
        task.setStatus("COMPLETED");
        task.setErrorMsg(null);
        taskMapper.updateById(task);
    }

    private byte[] readImageBytes(KnowledgeGraphImage image) {
        if (image.getImageUrl() == null || !image.getImageUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.INTERNAL, "图片文件引用缺失");
        }
        FileRecord record = fileStorageService.findRecordById(Long.parseLong(image.getImageUrl().substring(3)));
        return fileStorageService.readBytes(record);
    }

    /** 删除任务旧图片行与关联文件/PDF（重新生成场景） */
    private void deleteTaskAssets(KnowledgeGraphTask task) {
        List<KnowledgeGraphImage> oldImages = taskImages(task.getId());
        for (KnowledgeGraphImage image : oldImages) {
            if (image.getImageUrl() != null && image.getImageUrl().startsWith("fr:")) {
                try {
                    FileRecord record = fileStorageService.findRecordById(
                            Long.parseLong(image.getImageUrl().substring(3)));
                    fileStorageService.deleteQuietly(record);
                } catch (Exception ignore) {
                    // 文件记录缺失时静默跳过（不影响重新生成）
                }
            }
            imageMapper.deleteById(image.getId());
        }
        if (task.getPdfUrl() != null && task.getPdfUrl().startsWith("fr:")) {
            try {
                FileRecord record = fileStorageService.findRecordById(
                        Long.parseLong(task.getPdfUrl().substring(3)));
                fileStorageService.deleteQuietly(record);
            } catch (Exception ignore) {
                // 同上
            }
        }
    }

    private List<KnowledgeGraphImage> taskImages(Long taskId) {
        return imageMapper.selectList(new LambdaQueryWrapper<KnowledgeGraphImage>()
                .eq(KnowledgeGraphImage::getTaskId, taskId)
                .orderByAsc(KnowledgeGraphImage::getSeq));
    }

    private FilePayload toPayload(KnowledgeGraphImage image, String namePrefix) {
        if (image.getImageUrl() == null || !image.getImageUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "图片资源引用无效");
        }
        FileRecord record = fileStorageService.findRecordById(
                Long.parseLong(image.getImageUrl().substring(3)));
        if (record == null || record.getMimeType() == null
                || !"knowledgegraph".equals(record.getBizType())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "图片资源归属校验失败");
        }
        byte[] bytes = fileStorageService.readBytes(record);
        String extension = "image/png".equals(record.getMimeType()) ? ".png" : ".jpg";
        return new FilePayload(bytes, record.getMimeType(), namePrefix + "-" + image.getSeq() + extension);
    }

    private FilePayload pdfPayload(KnowledgeGraphTask task) {
        if (task.getPdfUrl() == null || !task.getPdfUrl().startsWith("fr:")) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "PDF 尚未生成");
        }
        FileRecord record = fileStorageService.findRecordById(Long.parseLong(task.getPdfUrl().substring(3)));
        if (record == null || !"application/pdf".equalsIgnoreCase(record.getMimeType())) {
            throw new BusinessException(ErrorCode.RESOURCE_ACCESS_DENIED, "PDF 资源无效或已被替换");
        }
        byte[] bytes = fileStorageService.readBytes(record);
        return new FilePayload(bytes, "application/pdf", "knowledge-graph-" + task.getId() + ".pdf");
    }

    private StudentKnowledgeGraphItem toStudentItem(KnowledgeGraphTask task) {
        return new StudentKnowledgeGraphItem(task.getId(), task.getTitle(),
                className(task.getClassId()), resolveKnowledgeNames(task),
                task.getDoneImageCount(), task.getUpdatedAt());
    }

    private String className(Long classId) {
        SchoolClass schoolClass = schoolClassMapper.selectById(classId);
        return schoolClass == null ? "" : schoolClass.getName();
    }

    private String resolveKnowledgeNames(KnowledgeGraphTask task) {
        List<Long> ids = splitIds(task.getKnowledgeIds());
        if (ids.isEmpty()) {
            return "";
        }
        return knowledgeMapper.selectBatchIds(ids).stream()
                .map(Knowledge::getName).collect(Collectors.joining("、"));
    }

    private KnowledgeGraphTaskView toView(KnowledgeGraphTask task) {
        String contentModelName = modelName(task.getContentModelId());
        String imageModelName = modelName(task.getImageModelId());
        List<KnowledgeGraphTaskView.KnowledgeGraphImageView> images = taskImages(task.getId()).stream()
                .map(img -> new KnowledgeGraphTaskView.KnowledgeGraphImageView(
                        img.getId(), img.getSeq(), img.getStatus(), img.getImageUrl(), img.getErrorMsg(),
                        img.getPlanVersion(), img.getSecurityEventId()))
                .toList();
        List<com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView> checks = new ArrayList<>();
        checks.addAll(securityTraceService.list(AiSecurityTraceService.SCENE_KG_PLAN,
                AiSecurityTraceService.SUBJECT_KG_TASK, task.getId()));
        checks.addAll(securityTraceService.list(AiSecurityTraceService.SCENE_KG_IMAGE,
                AiSecurityTraceService.SUBJECT_KG_TASK, task.getId()));
        return new KnowledgeGraphTaskView(
                task.getId(), task.getClassId(), className(task.getClassId()), task.getTitle(),
                splitIds(task.getKnowledgeIds()), resolveKnowledgeNames(task),
                task.getContentModelId(), contentModelName,
                task.getImageModelId(), imageModelName,
                task.getContentPlan(), task.getPlanVersion(), task.getPlanConfirmedAt(),
                task.getPlannedImageCount(), task.getDoneImageCount(),
                task.getStatus(), task.getErrorMsg(), task.getPdfUrl(), task.getPublishStatus(),
                task.getCreatedAt(), task.getUpdatedAt(), images, checks);
    }

    private String modelName(Long modelId) {
        if (modelId == null) {
            return null;
        }
        LlmModel model = llmModelMapper.selectById(modelId);
        return model == null ? null : model.getName();
    }

    private String writePlanJson(KnowledgeGraphPlan plan) {
        try {
            return objectMapper.writeValueAsString(plan);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL, "内容方案序列化失败");
        }
    }

    private LlmModelOption toOption(LlmModel model) {
        return new LlmModelOption(model.getId(), model.getName(), model.getModelId(), model.getScene());
    }

    private static String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static List<Long> splitIds(String joined) {
        if (joined == null || joined.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(joined.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(Long::valueOf).toList();
    }
}
