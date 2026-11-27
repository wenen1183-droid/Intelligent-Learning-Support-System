package com.zhuxue.smartstudy.module.chat.controller;

import com.zhuxue.smartstudy.audit.annotation.WebOperation;
import com.zhuxue.smartstudy.common.api.ApiResponse;
import com.zhuxue.smartstudy.common.api.PageResult;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageItem;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageSendRequest;
import com.zhuxue.smartstudy.module.chat.dto.ChatMessageSendResponse;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionCreateRequest;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionDetailResponse;
import com.zhuxue.smartstudy.module.chat.dto.ChatSessionListItem;
import com.zhuxue.smartstudy.module.chat.service.ChatService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 智能答疑接口（接口清单 2.7 /chat/sessions）。
 * 读接口允许学生本人、本班教师与管理员（规格 4.9.1）；写接口仅会话归属学生。
 */
@RestController
@RequestMapping("/api/v1/chat/sessions")
@Validated
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "CHAT_SESSION_CREATE", module = "CHAT", targetType = "CHAT_SESSION")
    public ResponseEntity<ApiResponse<Map<String, Long>>> create(
            @Valid @RequestBody ChatSessionCreateRequest request) {
        Long sessionId = chatService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(Map.of("sessionId", sessionId)));
    }

    @GetMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<PageResult<ChatSessionListItem>> page(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(chatService.page(page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER','ADMIN')")
    public ApiResponse<ChatSessionDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(chatService.detail(id));
    }

    @GetMapping("/{id}/messages")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER','ADMIN')")
    public ApiResponse<PageResult<ChatMessageItem>> messages(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(chatService.messages(id, page, size));
    }

    @PostMapping("/{id}/messages")
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "CHAT_MESSAGE_SEND", module = "CHAT", targetType = "CHAT_SESSION", targetId = "#id")
    public ApiResponse<ChatMessageSendResponse> send(@PathVariable Long id,
                                                     @Valid @RequestBody ChatMessageSendRequest request) {
        return ApiResponse.ok(chatService.send(id, request));
    }

    /** 会话安全检查记录（当前会话已授权范围内的真实检查结果） */
    @GetMapping("/{id}/security-checks")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER','ADMIN')")
    public ApiResponse<java.util.List<com.zhuxue.smartstudy.module.security.dto.AiSecurityCheckView>> securityChecks(
            @PathVariable Long id) {
        return ApiResponse.ok(chatService.securityChecks(id));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    @WebOperation(type = "CHAT_SESSION_CLOSE", module = "CHAT", targetType = "CHAT_SESSION", targetId = "#id")
    public ApiResponse<Void> close(@PathVariable Long id) {
        chatService.close(id);
        return ApiResponse.ok();
    }
}
