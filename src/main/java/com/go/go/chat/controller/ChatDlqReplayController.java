package com.go.go.chat.controller;

import com.go.go.chat.messaging.ChatDlqReplayService;
import com.go.go.chat.messaging.ChatDlqReplayService.DlqReplayResult;
import com.go.go.chat.messaging.ChatRabbitQueueMonitor;
import com.go.go.chat.messaging.ChatRabbitQueueMonitor.QueueSnapshot;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative REST endpoints for inspecting Chat RabbitMQ queue/DLQ depths
 * and performing audited, idempotent DLQ replays (AC-12, AC-13).
 */
@RestController
@RequestMapping("/api/v1/chat/admin/dlq")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
@Tag(name = "Chat RabbitMQ Ops", description = "Queue depth monitoring and controlled DLQ replay for administrators")
@SecurityRequirement(name = "bearerAuth")
public class ChatDlqReplayController {

    private final ChatRabbitQueueMonitor queueMonitor;
    private final ChatDlqReplayService dlqReplayService;
    private final AuthenticatedAccountResolver accountResolver;

    @GetMapping("/queues")
    @Operation(summary = "Inspect queue depth and consumer counts across Chat main, retry, and DLQ queues")
    public ResponseEntity<ApiResponse<List<QueueSnapshot>>> inspectQueues(Authentication authentication) {
        requireAdminOperator(authentication);
        return ResponseEntity.ok(ApiResponse.ok(queueMonitor.collectQueueSnapshots()));
    }

    @PostMapping("/replay")
    @Operation(summary = "Replay messages from a Chat DLQ back to its main queue with audit logging")
    public ResponseEntity<ApiResponse<DlqReplayResult>> replayDlq(
            @RequestBody DlqReplayRequest replayRequest, Authentication authentication) {
        UUID operatorAccountId = requireAdminOperator(authentication);
        DlqReplayResult replayResult = dlqReplayService.replayDeadLetterMessages(
                replayRequest.dlqName(),
                replayRequest.maxMessages(),
                replayRequest.resetRetryCount(),
                operatorAccountId);
        return ResponseEntity.ok(ApiResponse.ok(replayResult));
    }

    private UUID requireAdminOperator(Authentication authentication) {
        UUID accountId = accountResolver.requireAccountId(authentication);
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        if (!isAdmin) {
            throw new AccessDeniedException("Admin role is required for RabbitMQ DLQ operations");
        }
        return accountId;
    }

    public record DlqReplayRequest(
            @NotBlank String dlqName,
            @Min(1) @Max(100) int maxMessages,
            boolean resetRetryCount) {
    }
}
