package com.go.go.chat.listener;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.service.ChatChannelService;
import com.go.go.project.contract.ProjectCreatedEvent;
import com.go.go.project.contract.ProjectMemberAddedEvent;
import com.go.go.project.contract.ProjectMembershipRevokedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Synchronizes the Default Project Channel in MongoDB after PostgreSQL project and membership
 * transactions commit, isolating MongoDB write issues from core PostgreSQL operations.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatProjectChannelEventListener {

    private final ChatChannelService chatChannelService;
    private final ChatMetrics chatMetrics;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProjectCreated(ProjectCreatedEvent event) {
        try {
            chatChannelService.ensureDefaultProjectChannel(event.projectId(), event.ownerAccountId());
        } catch (RuntimeException ex) {
            log.warn("Failed to create default chat channel for project {}", event.projectId(), ex);
            chatMetrics.incrementDbWriteError("default_channel_create");
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProjectMemberAdded(ProjectMemberAddedEvent event) {
        try {
            chatChannelService.syncMemberToDefaultProjectChannel(
                    event.projectId(), event.accountId(), event.addedBy());
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to sync member {} to default chat channel in project {}",
                    event.accountId(),
                    event.projectId(),
                    ex);
            chatMetrics.incrementDbWriteError("default_channel_member_sync");
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProjectMembershipRevoked(ProjectMembershipRevokedEvent event) {
        try {
            chatChannelService.revokeMemberFromProjectChannels(
                    event.projectId(), event.accountId(), event.revokedBy());
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to revoke member {} from chat channels in project {}",
                    event.accountId(),
                    event.projectId(),
                    ex);
            chatMetrics.incrementDbWriteError("channel_project_membership_revoked");
        }
    }
}
