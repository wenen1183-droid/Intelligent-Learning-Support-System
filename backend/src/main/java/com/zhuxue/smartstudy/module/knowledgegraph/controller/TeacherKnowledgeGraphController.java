package com.zhuxue.smartstudy.module.knowledgegraph.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.FilePayload;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.HotKnowledgeItem;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlanRequest;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphPlanView;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphStatusResponse;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphTaskCreateRequest;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.KnowledgeGraphTaskView;
import com.zhuxue.smartstudy.module.knowledgegraph.service.KnowledgeGraphService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 教师端 AI 知识图解接口（V2.11 M5）。
 * 第一步：状态/创建/查询；第二步：高频错题、方案生成与确认、图片生成与重试、
 * PDF 重试、下发，以及图片/PDF 代理下载（供应商临时 URL 不暴露）。
 */
@RestController
@RequestMapping("/api/v1/teacher/knowledge-graphs")
@PreAuthorize("hasRole('TEACHER')")
public class TeacherKnowledgeGraphController {

    private final KnowledgeGraphService knowledgeGraphService;

    public TeacherKnowledgeGraphController(KnowledgeGraphService knowledgeGraphService) {
        this.knowledgeGraphService = knowledgeGraphService;
    }

    /** 模块配置状态（内容规划模型/图像生成模型是否就绪，密钥不返回） */
    @GetMapping("/status")
    public ApiResponse<KnowledgeGraphStatusResponse> status() {
        return ApiResponse.ok(knowledgeGraphService.status());
    }

    /** 班级高频错题知识点统计（选择知识点的数据来源） */
    @GetMapping("/hot-knowledge")
    public ApiResponse<List<HotKnowledgeItem>> hotKnowledge(@RequestParam Long classId,
                                                             @RequestParam(defaultValue = "10") int limit) {
        return ApiResponse.ok(knowledgeGraphService.hotKnowledge(classId, limit));
    }

    /** 创建图解任务（PLANNING，仅写入教师真实选择） */
    @PostMapping
    @WebOperation(type = "KNOWLEDGE_GRAPH_CREATE", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#request.classId")
    public ApiResponse<Long> create(@Valid @RequestBody KnowledgeGraphTaskCreateRequest request) {
        return ApiResponse.ok(knowledgeGraphService.create(request));
    }

    /** 任务列表（教师本人） */
    @GetMapping("/tasks")
    public ApiResponse<PageResult<KnowledgeGraphTaskView>> page(@RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(knowledgeGraphService.page(page, size));
    }

    /** 任务详情（含方案与逐张图片结果） */
    @GetMapping("/tasks/{id}")
    public ApiResponse<KnowledgeGraphTaskView> view(@PathVariable Long id) {
        return ApiResponse.ok(knowledgeGraphService.view(id));
    }

    /** 生成内容方案（真实调用内容规划模型） */
    @PostMapping("/tasks/{id}/plan")
    @WebOperation(type = "KNOWLEDGE_GRAPH_PLAN", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<KnowledgeGraphPlanView> generatePlan(@PathVariable Long id,
                                                            @RequestBody(required = false) KnowledgeGraphPlanRequest request) {
        return ApiResponse.ok(knowledgeGraphService.generatePlan(id, request == null
                ? new KnowledgeGraphPlanRequest(null, null) : request));
    }

    /** 确认内容方案（锁定图片数量） */
    @PostMapping("/tasks/{id}/plan/confirm")
    @WebOperation(type = "KNOWLEDGE_GRAPH_PLAN_CONFIRM", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<Void> confirmPlan(@PathVariable Long id) {
        knowledgeGraphService.confirmPlan(id);
        return ApiResponse.ok();
    }

    /** 启动图片生成（异步逐张真实生成） */
    @PostMapping("/tasks/{id}/generate")
    @WebOperation(type = "KNOWLEDGE_GRAPH_GENERATE", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<Void> startGeneration(@PathVariable Long id) {
        knowledgeGraphService.startGeneration(id);
        return ApiResponse.ok();
    }

    /** 单张失败图片重试 */
    @PostMapping("/tasks/{id}/images/{imageId}/retry")
    @WebOperation(type = "KNOWLEDGE_GRAPH_IMAGE_RETRY", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_IMAGE", targetId = "#imageId")
    public ApiResponse<Void> retryImage(@PathVariable Long id, @PathVariable Long imageId) {
        knowledgeGraphService.retryImage(id, imageId);
        return ApiResponse.ok();
    }

    /** 图片全部完成后重试 PDF 合成 */
    @PostMapping("/tasks/{id}/pdf/retry")
    @WebOperation(type = "KNOWLEDGE_GRAPH_PDF_RETRY", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<Void> retryPdf(@PathVariable Long id) {
        knowledgeGraphService.retryPdf(id);
        return ApiResponse.ok();
    }

    /** 下发（学生可见） */
    @PostMapping("/tasks/{id}/publish")
    @WebOperation(type = "KNOWLEDGE_GRAPH_PUBLISH", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<Void> publish(@PathVariable Long id) {
        knowledgeGraphService.publish(id);
        return ApiResponse.ok();
    }

    /** 删除图解任务（含图片与 PDF；生成中不可删；已下发任务删除后学生端同步不可见） */
    @DeleteMapping("/tasks/{id}")
    @WebOperation(type = "KNOWLEDGE_GRAPH_DELETE", module = "KNOWLEDGE_GRAPH",
            targetType = "KNOWLEDGE_GRAPH_TASK", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        knowledgeGraphService.deleteTask(id);
        return ApiResponse.ok();
    }

    /** 教师下载任务图片（代理本地存储文件） */
    @GetMapping("/images/{imageId}/file")
    public ResponseEntity<byte[]> imageFile(@PathVariable Long imageId) {
        FilePayload payload = knowledgeGraphService.teacherImageFile(imageId);
        return fileResponse(payload);
    }

    /** 教师下载任务 PDF */
    @GetMapping("/tasks/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        FilePayload payload = knowledgeGraphService.teacherPdf(id);
        return fileResponse(payload);
    }

    private ResponseEntity<byte[]> fileResponse(FilePayload payload) {
        String encodedName = URLEncoder.encode(payload.fileName(), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename*=UTF-8''" + encodedName)
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .body(payload.content());
    }
}
