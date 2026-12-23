package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.contract.SharedPostStatus;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatChannelPostRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.authorization.ProjectAccessService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Batch-resolves viewer-scoped previews for shared Channel posts ({@code D16}), ensuring users
 * without active membership in the source Channel (or Project) only see {@link SharedPostStatus#UNAVAILABLE}.
 */
@Service
@RequiredArgsConstructor
public class ChatChannelPostPreviewQueryImpl implements ChatChannelPostPreviewQuery {

    private static final int CONTENT_PREVIEW_MAX_CODE_POINTS = 200;

    private final ChatChannelPostRepository postRepository;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ProjectAccessService projectAccessService;
    private final AccountQueryService accountQueryService;

    @Override
    public Map<UUID, ChatSharedPostPreviewResponse> resolvePreviews(Set<UUID> postIds, UUID viewerAccountId) {
        if (postIds == null || postIds.isEmpty()) {
            return Map.of();
        }

        Set<UUID> requestedIds = new HashSet<>();
        for (UUID postId : postIds) {
            if (postId != null) {
                requestedIds.add(postId);
            }
        }
        if (requestedIds.isEmpty()) {
            return Map.of();
        }

        Map<UUID, ChatChannelPostDocument> postsById = new HashMap<>();
        for (ChatChannelPostDocument post : postRepository.findAllById(requestedIds)) {
            postsById.put(post.getId(), post);
        }

        boolean viewerEnabled = viewerAccountId != null && accountQueryService.isAccountEnabled(viewerAccountId);
        Set<UUID> activeViewerRoomIds = new HashSet<>();
        if (viewerEnabled) {
            for (ChatRoomMemberDocument member :
                    memberRepository.findByAccountIdAndStatus(viewerAccountId, ChatMemberStatus.ACTIVE)) {
                activeViewerRoomIds.add(member.getRoomId());
            }
        }

        Set<UUID> sourceChannelIds = new HashSet<>();
        Set<UUID> authorIds = new HashSet<>();
        for (ChatChannelPostDocument post : postsById.values()) {
            if (!post.isDeleted()) {
                if (post.getChannelId() != null) {
                    sourceChannelIds.add(post.getChannelId());
                }
                if (post.getAuthorAccountId() != null) {
                    authorIds.add(post.getAuthorAccountId());
                }
            }
        }

        Map<UUID, ChatRoomDocument> channelsById = new HashMap<>();
        Set<UUID> projectIdsToCheck = new HashSet<>();
        if (!sourceChannelIds.isEmpty()) {
            for (ChatRoomDocument room : roomRepository.findAllById(sourceChannelIds)) {
                channelsById.put(room.getId(), room);
                if (room.getProjectId() != null) {
                    projectIdsToCheck.add(room.getProjectId());
                }
            }
        }

        Map<UUID, Boolean> viewerProjectAccess = new HashMap<>();
        if (viewerEnabled) {
            for (UUID projectId : projectIdsToCheck) {
                viewerProjectAccess.put(
                        projectId,
                        projectAccessService.findProjectAccessSnapshot(projectId, viewerAccountId).isPresent());
            }
        }

        Map<UUID, AccountSummary> authorsById =
                authorIds.isEmpty() ? Map.of() : accountQueryService.findAccountSummariesByIds(authorIds);

        Map<UUID, ChatSharedPostPreviewResponse> result = new HashMap<>(requestedIds.size());
        for (UUID postId : requestedIds) {
            ChatChannelPostDocument post = postsById.get(postId);
            if (post == null) {
                result.put(postId, unavailable(postId));
                continue;
            }
            if (post.isDeleted()) {
                result.put(postId, deleted(postId));
                continue;
            }
            if (!post.isPublished()) {
                result.put(postId, unavailable(postId));
                continue;
            }
            ChatRoomDocument sourceChannel = channelsById.get(post.getChannelId());
            if (!viewerEnabled
                    || sourceChannel == null
                    || sourceChannel.getRoomType() != ChatRoomType.CHANNEL
                    || !activeViewerRoomIds.contains(sourceChannel.getId())
                    || (sourceChannel.getProjectId() != null
                            && !Boolean.TRUE.equals(viewerProjectAccess.get(sourceChannel.getProjectId())))) {
                result.put(postId, unavailable(postId));
                continue;
            }

            AccountSummary author = authorsById.get(post.getAuthorAccountId());
            result.put(
                    postId,
                    new ChatSharedPostPreviewResponse(
                            postId,
                            SharedPostStatus.AVAILABLE,
                            sourceChannel.getId(),
                            sourceChannel.getProjectId(),
                            sourceChannel.getName(),
                            author != null ? author.displayName() : null,
                            author != null ? author.avatarUrl() : null,
                            post.getPostCategory(),
                            post.getTitle(),
                            truncatePreview(post.getContent()),
                            post.getCreatedAt()));
        }
        return result;
    }

    private static ChatSharedPostPreviewResponse unavailable(UUID postId) {
        return new ChatSharedPostPreviewResponse(
                postId, SharedPostStatus.UNAVAILABLE, null, null, null, null, null, null, null, null, null);
    }

    private static ChatSharedPostPreviewResponse deleted(UUID postId) {
        return new ChatSharedPostPreviewResponse(
                postId, SharedPostStatus.DELETED, null, null, null, null, null, null, null, null, null);
    }

    private static String truncatePreview(String content) {
        if (content == null || content.isEmpty()) {
            return content;
        }
        int totalCodePoints = content.codePointCount(0, content.length());
        if (totalCodePoints <= CONTENT_PREVIEW_MAX_CODE_POINTS) {
            return content;
        }
        int endIndex = content.offsetByCodePoints(0, CONTENT_PREVIEW_MAX_CODE_POINTS);
        return content.substring(0, endIndex);
    }
}
