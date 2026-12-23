package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.chat.config.ChatChannelScheduleProperties;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatChannelPostStatus;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatChannelPostRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectActiveMember;
import com.go.go.common.authorization.ProjectAccessService.ProjectDefaultChannelSeed;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Claims due {@code SCHEDULED} Channel posts and publishes them once after rechecking Project/Channel
 * archive state and author membership/permissions ({@code US-CHAT-V2-19} / {@code D-V2-10}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatChannelPostScheduleServiceImpl implements ChatChannelPostScheduleService {

    private static final int MAX_ERROR_LENGTH = 500;
    private static final int MAX_BACKOFF_SHIFT = 10;
    private static final int MAX_PREVIEW_CHARS = 160;

    private final ChatChannelPostRepository postRepository;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ProjectAccessService projectAccessService;
    private final AccountQueryService accountQueryService;
    private final ChatChannelPostService chatChannelPostService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final ChatChannelScheduleProperties scheduleProperties;
    private final ChatMetrics chatMetrics;

    @Override
    public int processDueScheduledPosts() {
        int publishedCount = 0;
        int batchSize = scheduleProperties.getBatchSize();
        // Snapshot cutoff once per batch so slow transient errors are never re-claimed within the same loop.
        Instant batchStartedAt = Instant.now();

        for (int index = 0; index < batchSize; index++) {
            Instant leaseUntil = Instant.now().plusMillis(scheduleProperties.getLeaseDurationMs());
            Optional<ChatChannelPostDocument> claimedOpt =
                    postRepository.claimNextDueScheduledPost(batchStartedAt, leaseUntil);
            if (claimedOpt.isEmpty()) {
                break;
            }
            if (processSinglePost(claimedOpt.get())) {
                publishedCount++;
            }
        }
        return publishedCount;
    }

    private boolean processSinglePost(ChatChannelPostDocument claimed) {
        try {
            ChatRoomDocument room = roomRepository.findById(claimed.getChannelId()).orElse(null);
            if (room == null || room.getRoomType() != ChatRoomType.CHANNEL) {
                markPermanentFailure(claimed, "CHANNEL_NOT_FOUND");
                return false;
            }

            List<ProjectActiveMember> activeProjectMembers = List.of();
            if (room.getProjectId() != null) {
                Optional<ProjectDefaultChannelSeed> projectSeedOpt =
                        projectAccessService.findProjectDefaultChannelSeed(room.getProjectId());
                if (projectSeedOpt.isPresent()) {
                    ProjectDefaultChannelSeed seed = projectSeedOpt.get();
                    if (seed.archivedAt() != null) {
                        markPermanentFailure(claimed, "PROJECT_ARCHIVED");
                        return false;
                    }
                    activeProjectMembers = seed.activeMembers();
                } else {
                    Optional<Boolean> archivedOpt =
                            projectAccessService.findProjectArchivedForWrite(room.getProjectId());
                    if (archivedOpt.isEmpty()) {
                        markPermanentFailure(claimed, "PROJECT_NOT_FOUND");
                        return false;
                    }
                    if (Boolean.TRUE.equals(archivedOpt.get())) {
                        markPermanentFailure(claimed, "PROJECT_ARCHIVED");
                        return false;
                    }
                }
            }

            if (room.isArchived()) {
                markPermanentFailure(claimed, "CHANNEL_ARCHIVED");
                return false;
            }

            if (!isAuthorAuthorizedToPublish(room, claimed.getAuthorAccountId(), activeProjectMembers)) {
                moveToActionRequiredAndNotifyOwner(claimed, room, activeProjectMembers);
                return false;
            }

            chatChannelPostService.completeScheduledPublication(room, claimed);
            chatMetrics.incrementScheduledPostPublished();
            return true;
        } catch (RuntimeException ex) {
            handleTransientFailure(claimed, ex);
            return false;
        }
    }

    private boolean isAuthorAuthorizedToPublish(
            ChatRoomDocument room, UUID authorAccountId, List<ProjectActiveMember> activeProjectMembers) {
        if (authorAccountId == null || !accountQueryService.isAccountEnabled(authorAccountId)) {
            return false;
        }
        Optional<ChatRoomMemberDocument> channelMemberOpt =
                memberRepository.findByRoomIdAndAccountIdAndStatus(room.getId(), authorAccountId, ChatMemberStatus.ACTIVE);
        if (channelMemberOpt.isEmpty()) {
            return false;
        }
        if (room.getProjectId() != null) {
            ProjectRole role = activeProjectMembers.stream()
                    .filter(m -> authorAccountId.equals(m.accountId()))
                    .map(ProjectActiveMember::role)
                    .findFirst()
                    .orElse(null);
            return role != null && role != ProjectRole.VIEWER;
        }
        return true;
    }

    private void moveToActionRequiredAndNotifyOwner(
            ChatChannelPostDocument post,
            ChatRoomDocument room,
            List<ProjectActiveMember> activeProjectMembers) {
        post.setPublicationStatus(ChatChannelPostStatus.ACTION_REQUIRED);
        post.setPublishFailureReason("AUTHOR_REMOVED_OR_UNAUTHORIZED");
        post.setPublishLeaseExpiresAt(null);
        post.setNextPublishAttemptAt(null);
        postRepository.save(post);
        chatMetrics.incrementScheduledPostActionRequired();

        Set<UUID> ownerRecipients = resolveChannelOwnerRecipients(room, activeProjectMembers);
        if (applicationEventPublisher != null && !ownerRecipients.isEmpty()) {
            applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                    "CHAT_SCHEDULED_POST_ACTION_REQUIRED",
                    room.getProjectId(),
                    post.getAuthorAccountId(),
                    "CHANNEL_POST",
                    post.getId(),
                    room.getId(),
                    "CHANNEL",
                    room.getName(),
                    buildPreviewText(post),
                    ownerRecipients,
                    Instant.now()));
        }
    }

    private Set<UUID> resolveChannelOwnerRecipients(
            ChatRoomDocument room, List<ProjectActiveMember> activeProjectMembers) {
        List<ChatRoomMemberDocument> activeChannelMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        if (room.getProjectId() == null) {
            return activeChannelMembers.stream()
                    .filter(m -> m.getRoomRole() == ChatRoomRole.ADMIN)
                    .map(ChatRoomMemberDocument::getAccountId)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }

        Map<UUID, ProjectRole> projectRolesById = activeProjectMembers.stream()
                .collect(Collectors.toMap(ProjectActiveMember::accountId, ProjectActiveMember::role, (a, b) -> a));
        Set<UUID> ownersInChannel = activeChannelMembers.stream()
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(id -> projectRolesById.get(id) == ProjectRole.OWNER)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!ownersInChannel.isEmpty()) {
            return ownersInChannel;
        }
        return activeProjectMembers.stream()
                .filter(m -> m.role() == ProjectRole.OWNER)
                .map(ProjectActiveMember::accountId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private void markPermanentFailure(ChatChannelPostDocument post, String reason) {
        post.setPublicationStatus(ChatChannelPostStatus.PUBLISH_FAILED);
        post.setPublishFailureReason(reason);
        post.setPublishLeaseExpiresAt(null);
        post.setNextPublishAttemptAt(null);
        postRepository.save(post);
        chatMetrics.incrementScheduledPostFailed(reason);
        log.warn(
                "Scheduled post cannot be published ({}): postId={}, channelId={}",
                reason,
                post.getId(),
                post.getChannelId());
    }

    private void handleTransientFailure(ChatChannelPostDocument post, RuntimeException ex) {
        int nextRetry = post.getPublishRetryCount() + 1;
        Instant failureTime = Instant.now();
        post.setPublishRetryCount(nextRetry);
        post.setPublishLeaseExpiresAt(null);
        post.setPublishFailureReason(summarizeError(ex));

        if (nextRetry >= scheduleProperties.getMaxRetries()) {
            post.setPublicationStatus(ChatChannelPostStatus.PUBLISH_FAILED);
            post.setNextPublishAttemptAt(null);
            chatMetrics.incrementScheduledPostFailed("RETRY_EXHAUSTED");
            log.error(
                    "Scheduled post exceeded maxRetries ({}): postId={}, channelId={}, error={}",
                    scheduleProperties.getMaxRetries(),
                    post.getId(),
                    post.getChannelId(),
                    post.getPublishFailureReason());
        } else {
            long delayMs = computeBackoffMillis(nextRetry);
            post.setPublicationStatus(ChatChannelPostStatus.SCHEDULED);
            post.setNextPublishAttemptAt(failureTime.plusMillis(delayMs));
            log.warn(
                    "Scheduled post publish failed (retry {}/{} in {}ms): postId={}, channelId={}, error={}",
                    nextRetry,
                    scheduleProperties.getMaxRetries(),
                    delayMs,
                    post.getId(),
                    post.getChannelId(),
                    post.getPublishFailureReason());
        }
        postRepository.save(post);
    }

    private long computeBackoffMillis(int retryCount) {
        int shift = Math.min(Math.max(retryCount - 1, 0), MAX_BACKOFF_SHIFT);
        return scheduleProperties.getInitialBackoffMs() * (1L << shift);
    }

    private static String buildPreviewText(ChatChannelPostDocument post) {
        String preview = ChatLastActivityService.summarizePreview(post.getTitle(), post.getContent());
        if (!StringUtils.hasText(preview)) {
            return null;
        }
        return preview.length() <= MAX_PREVIEW_CHARS ? preview : preview.substring(0, MAX_PREVIEW_CHARS - 3) + "...";
    }

    private static String summarizeError(Throwable ex) {
        String rawMessage = ex.getMessage();
        String base = (rawMessage == null || rawMessage.isBlank())
                ? ex.getClass().getSimpleName()
                : ex.getClass().getSimpleName() + ": " + rawMessage.trim();
        return base.length() <= MAX_ERROR_LENGTH ? base : base.substring(0, MAX_ERROR_LENGTH);
    }
}
