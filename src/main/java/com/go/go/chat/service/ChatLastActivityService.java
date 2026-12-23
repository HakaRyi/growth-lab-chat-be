package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.contract.ChatRoomLastActivityResponse;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Handles business rules, per-viewer fallback resolution, preview formatting, and DTO mapping
 * for {@link ChatRoomDocument.LastActivity}.
 */
@Service
@RequiredArgsConstructor
public class ChatLastActivityService {

    private static final int MAX_PREVIEW_CHARS = 240;

    private final ChatRoomSequenceRepository chatRoomSequenceRepository;

    /**
     * Resolves preview text and activity kind before updating {@code chat_rooms.lastActivity}
     * in place when editing, revoking, or deleting the latest entry.
     */
    public void updateLastActivityIfMatchesSource(
            UUID roomId, UUID sourceId, String kind, String title, String content, boolean hasSharedPost) {
        if (roomId == null || sourceId == null) {
            return;
        }
        boolean masked = "REVOKED".equals(kind) || "DELETED".equals(kind);
        String preview = masked ? null : summarizePreview(title, content);
        String resolvedKind = (!masked && preview == null && hasSharedPost) ? "SHARED_POST" : kind;
        chatRoomSequenceRepository.updateLastActivityFields(roomId, sourceId, resolvedKind, preview);
    }

    /**
     * Resolves per-viewer {@code lastActivity} snapshots, falling back to the latest non-hidden
     * message in the room whenever {@code room.lastActivity.sourceId} was hidden by {@code callerAccountId}.
     */
    public Map<UUID, ChatRoomDocument.LastActivity> resolveVisibleLastActivities(
            Collection<ChatRoomDocument> rooms,
            Map<UUID, ChatRoomMemberDocument> memberByRoomId,
            UUID callerAccountId) {
        if (rooms == null || rooms.isEmpty()) {
            return Map.of();
        }
        Set<UUID> sourceIds = rooms.stream()
                .map(ChatRoomDocument::getLastActivity)
                .filter(Objects::nonNull)
                .map(ChatRoomDocument.LastActivity::getSourceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<UUID> hiddenSourceMessageIds =
                chatRoomSequenceRepository.findHiddenMessageIds(sourceIds, callerAccountId);

        Map<UUID, ChatRoomDocument.LastActivity> resolvedByRoomId = new HashMap<>(rooms.size());
        for (ChatRoomDocument chatRoom : rooms) {
            ChatRoomDocument.LastActivity roomActivity = chatRoom.getLastActivity();
            if (roomActivity == null
                    || roomActivity.getSourceId() == null
                    || !hiddenSourceMessageIds.contains(roomActivity.getSourceId())) {
                resolvedByRoomId.put(chatRoom.getId(), roomActivity);
                continue;
            }
            ChatRoomMemberDocument callerMembership =
                    memberByRoomId != null ? memberByRoomId.get(chatRoom.getId()) : null;
            Long visibleFromSeq = callerMembership != null ? callerMembership.getVisibleFromSeq() : null;
            resolvedByRoomId.put(
                    chatRoom.getId(),
                    findLatestVisibleActivity(chatRoom.getId(), visibleFromSeq, callerAccountId));
        }
        return resolvedByRoomId;
    }

    private ChatRoomDocument.LastActivity findLatestVisibleActivity(
            UUID roomId, Long visibleFromSeq, UUID callerAccountId) {
        ChatMessageDocument latestVisibleMessage = chatRoomSequenceRepository
                .findLatestVisibleMessage(roomId, visibleFromSeq, callerAccountId)
                .orElse(null);
        if (latestVisibleMessage == null) {
            return null;
        }
        if (latestVisibleMessage.isRevoked()) {
            return createLastActivity(
                    latestVisibleMessage.getId(),
                    "REVOKED",
                    latestVisibleMessage.getSenderAccountId(),
                    null,
                    null,
                    false,
                    latestVisibleMessage.getCreatedAt());
        }
        return createLastActivity(
                latestVisibleMessage.getId(),
                "MESSAGE",
                latestVisibleMessage.getSenderAccountId(),
                null,
                latestVisibleMessage.getContent(),
                latestVisibleMessage.getSharedPostId() != null,
                latestVisibleMessage.getGif() != null,
                latestVisibleMessage.getCreatedAt());
    }

    public static ChatRoomDocument.LastActivity createLastActivity(
            UUID sourceId,
            String kind,
            UUID senderAccountId,
            String title,
            String content,
            boolean hasSharedPost,
            Instant occurredAt) {
        return createLastActivity(
                sourceId,
                kind,
                senderAccountId,
                title,
                content,
                hasSharedPost,
                false,
                occurredAt);
    }

    public static ChatRoomDocument.LastActivity createLastActivity(
            UUID sourceId,
            String kind,
            UUID senderAccountId,
            String title,
            String content,
            boolean hasSharedPost,
            boolean hasGif,
            Instant occurredAt) {
        String preview = summarizePreview(title, content);
        String resolvedKind = kind;
        if (preview == null) {
            if (hasSharedPost) {
                resolvedKind = "SHARED_POST";
            } else if (hasGif) {
                resolvedKind = "GIF";
            }
        }
        ChatRoomDocument.LastActivity activity = new ChatRoomDocument.LastActivity();
        activity.setSourceId(sourceId);
        activity.setKind(resolvedKind);
        activity.setSenderAccountId(senderAccountId);
        activity.setPreviewText(preview);
        activity.setOccurredAt(occurredAt);
        return activity;
    }

    public static String summarizePreview(String title, String content) {
        String cleanTitle = normalizeSpace(title);
        String cleanContent = normalizeSpace(content);
        String combined;
        if (cleanTitle != null && cleanContent != null) {
            combined = cleanTitle + ": " + cleanContent;
        } else {
            combined = cleanTitle != null ? cleanTitle : cleanContent;
        }
        if (combined == null) {
            return null;
        }
        if (combined.length() <= MAX_PREVIEW_CHARS) {
            return combined;
        }
        return combined.substring(0, MAX_PREVIEW_CHARS - 3) + "...";
    }

    public static Set<UUID> collectLastActivitySenderIdsFromActivities(
            Collection<ChatRoomDocument.LastActivity> activities) {
        if (activities == null || activities.isEmpty()) {
            return Set.of();
        }
        return activities.stream()
                .filter(Objects::nonNull)
                .map(ChatRoomDocument.LastActivity::getSenderAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    public static Set<UUID> collectLastActivitySenderIds(Collection<ChatRoomDocument> rooms) {
        if (rooms == null || rooms.isEmpty()) {
            return Set.of();
        }
        return rooms.stream()
                .map(ChatRoomDocument::getLastActivity)
                .filter(Objects::nonNull)
                .map(ChatRoomDocument.LastActivity::getSenderAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    public static ChatRoomLastActivityResponse toLastActivityResponse(
            ChatRoomDocument.LastActivity activity, Map<UUID, AccountSummary> accountsById) {
        if (activity == null) {
            return null;
        }
        AccountSummary sender = (accountsById != null && activity.getSenderAccountId() != null)
                ? accountsById.get(activity.getSenderAccountId())
                : null;
        return new ChatRoomLastActivityResponse(
                activity.getSourceId(),
                activity.getKind(),
                activity.getSenderAccountId(),
                sender != null ? sender.displayName() : null,
                activity.getPreviewText(),
                activity.getOccurredAt());
    }

    private static String normalizeSpace(String raw) {
        if (raw == null) {
            return null;
        }
        String collapsed = raw.replaceAll("\\s+", " ").trim();
        return collapsed.isEmpty() ? null : collapsed;
    }
}
