package com.zhuxue.smartstudy.module.knowledgegraph.controller;

import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.FilePayload;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.StudentKnowledgeGraphDetailView;
import com.zhuxue.smartstudy.module.knowledgegraph.dto.StudentKnowledgeGraphItem;
import com.zhuxue.smartstudy.module.knowledgegraph.service.KnowledgeGraphService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 学生端 AI 知识图解接口（V2.11 M5 第二步）。
 * 仅可见教师已下发（PUBLISHED）且本人所在班级的图解任务；图片/PDF 经代理下载。
 */
@RestController
@RequestMapping("/api/v1/student/knowledge-graphs")
@PreAuthorize("hasRole('STUDENT')")
public class StudentKnowledgeGraphController {

    private final KnowledgeGraphService knowledgeGraphService;

    public StudentKnowledgeGraphController(KnowledgeGraphService knowledgeGraphService) {
        this.knowledgeGraphService = knowledgeGraphService;
    }

    /** 已下发图解列表（本班） */
    @GetMapping
    public ApiResponse<PageResult<StudentKnowledgeGraphItem>> page(@RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(knowledgeGraphService.studentPage(page, size));
    }

    /** 图解详情（逐页图片 + 讲解） */
    @GetMapping("/{id}")
    public ApiResponse<StudentKnowledgeGraphDetailView> view(@PathVariable Long id) {
        return ApiResponse.ok(knowledgeGraphService.studentView(id));
    }

    /** 学生查看图片文件（代理本地存储文件） */
    @GetMapping("/images/{imageId}/file")
    public ResponseEntity<byte[]> imageFile(@PathVariable Long imageId) {
        FilePayload payload = knowledgeGraphService.studentImageFile(imageId);
        return fileResponse(payload);
    }

    /** 学生下载 PDF */
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        FilePayload payload = knowledgeGraphService.studentPdf(id);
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
