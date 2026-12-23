package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.contract.SharedPostStatus;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatChannelPostValidator.ValidatedPostFields;
import com.go.go.chat.policy.ChatChannelPostValidatorImpl;
import com.go.go.chat.policy.ChatChannelPostValidatorImpl.PostCursor;
import com.go.go.chat.repository.ChatChannelPostRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.service.ChatChannelPostPreviewQueryImpl;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.AppException;
import com.go.go.exception.FieldValidationException;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatChannelPostValidatorTest {

    private final ChatChannelPostValidatorImpl validator = new ChatChannelPostValidatorImpl();

    @Test
    void validatesContentCommentTitleCategoryPageSizeAndCursorUsingCodePoints() {
        String fiveThousandEmojis = "\uD83D\uDE80".repeat(5000);
        assertThat(validator.validateAndNormalizeContent("  " + fiveThousandEmojis + "  "))
                .hasSize(fiveThousandEmojis.length());

        String overLimitEmojis = "\uD83D\uDE80".repeat(5001);
        assertThatThrownBy(() -> validator.validateAndNormalizeContent(overLimitEmojis))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> validator.validateAndNormalizeContent("   "))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThat(validator.validateAndNormalizeOptionalComment("   ")).isNull();
        assertThat(validator.validateAndNormalizeOptionalComment("  note  ")).isEqualTo("note");
        assertThatThrownBy(() -> validator.validateAndNormalizeOptionalComment("bad\u0000comment"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        ValidatedPostFields defaults = validator.validatePostFields("  ", null);
        assertThat(defaults.normalizedTitle()).isNull();
        assertThat(defaults.category()).isEqualTo(ChatPostCategory.GENERAL);

        assertThatThrownBy(() -> validator.validatePostFields("x".repeat(201), ChatPostCategory.ANNOUNCEMENT))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThat(validator.validateAndResolvePageSize(null)).isEqualTo(20);
        assertThat(validator.validateAndResolvePageSize(50)).isEqualTo(50);
        assertThatThrownBy(() -> validator.validateAndResolvePageSize(0))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> validator.validateAndResolvePageSize(51))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        Instant now = Instant.parse("2026-12-01T03:00:00Z");
        UUID postId = UUID.randomUUID();
        String cursor = validator.encodeCursor(now, postId);
        PostCursor decoded = validator.decodeCursor(cursor);
        assertThat(decoded.createdAt()).isEqualTo(now);
        assertThat(decoded.postId()).isEqualTo(postId);

        assertThat(validator.decodeCursor("   ")).isNull();
        assertThatThrownBy(() -> validator.decodeCursor("not-valid-base64!!!"))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThat(validator.validateAndNormalizeOptionalContent(null)).isNull();
        assertThat(validator.validateAndNormalizeOptionalContent("   ")).isNull();
        assertThat(validator.validateAndNormalizeOptionalContent("  hello  ")).isEqualTo("hello");
        assertThatThrownBy(() -> validator.validateAndNormalizeOptionalContent(overLimitEmojis))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThat(validator.validateAndNormalizeSearchQuery("  release notes  ")).isEqualTo("release notes");
        assertThatThrownBy(() -> validator.validateAndNormalizeSearchQuery("   "))
                .isInstanceOf(FieldValidationException.class);
        assertThatThrownBy(() -> validator.validateAndNormalizeSearchQuery("a".repeat(101)))
                .isInstanceOf(FieldValidationException.class);
        assertThat(validator.validateAndResolveSearchLimit(null)).isEqualTo(20);
        assertThat(validator.validateAndResolveSearchLimit(0)).isEqualTo(1);
        assertThat(validator.validateAndResolveSearchLimit(100)).isEqualTo(50);
    }

    @Test
    void resolvesViewerScopedPreviewsForAvailableDeletedAndUnauthorizedPosts() {
        ChatChannelPostRepository postRepository = mock(ChatChannelPostRepository.class);
        ChatRoomRepository roomRepository = mock(ChatRoomRepository.class);
        ChatRoomMemberRepository memberRepository = mock(ChatRoomMemberRepository.class);
        ProjectAccessService projectAccessService = mock(ProjectAccessService.class);
        AccountQueryService accountQueryService = mock(AccountQueryService.class);

        ChatChannelPostPreviewQueryImpl query = new ChatChannelPostPreviewQueryImpl(
                postRepository, roomRepository, memberRepository, projectAccessService, accountQueryService);

        UUID viewerId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID allowedChannelId = UUID.randomUUID();
        UUID secretChannelId = UUID.randomUUID();

        UUID availablePostId = UUID.randomUUID();
        UUID unavailablePostId = UUID.randomUUID();
        UUID deletedPostId = UUID.randomUUID();
        UUID missingPostId = UUID.randomUUID();

        String longEmojiBody = "\uD83D\uDE80".repeat(250);
        ChatChannelPostDocument availablePost = new ChatChannelPostDocument();
        availablePost.setId(availablePostId);
        availablePost.setChannelId(allowedChannelId);
        availablePost.setProjectId(projectId);
        availablePost.setAuthorAccountId(authorId);
        availablePost.setTitle("Release Notes");
        availablePost.setContent(longEmojiBody);

        ChatChannelPostDocument unavailablePost = new ChatChannelPostDocument();
        unavailablePost.setId(unavailablePostId);
        unavailablePost.setChannelId(secretChannelId);
        unavailablePost.setProjectId(projectId);
        unavailablePost.setAuthorAccountId(authorId);
        unavailablePost.setTitle("Private");
        unavailablePost.setContent("Secret content");

        ChatChannelPostDocument deletedPost = new ChatChannelPostDocument();
        deletedPost.setId(deletedPostId);
        deletedPost.setChannelId(allowedChannelId);
        deletedPost.setProjectId(projectId);
        deletedPost.setAuthorAccountId(authorId);
        deletedPost.setTitle("Deleted");
        deletedPost.setContent("Gone");
        deletedPost.setDeletedAt(Instant.now());

        ChatRoomDocument allowedChannel = new ChatRoomDocument();
        allowedChannel.setId(allowedChannelId);
        allowedChannel.setRoomType(ChatRoomType.CHANNEL);
        allowedChannel.setProjectId(projectId);
        allowedChannel.setName("General");

        ChatRoomDocument secretChannel = new ChatRoomDocument();
        secretChannel.setId(secretChannelId);
        secretChannel.setRoomType(ChatRoomType.CHANNEL);
        secretChannel.setProjectId(projectId);
        secretChannel.setName("Secret");

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(allowedChannelId);
        membership.setAccountId(viewerId);
        membership.setStatus(ChatMemberStatus.ACTIVE);

        when(accountQueryService.isAccountEnabled(viewerId)).thenReturn(true);
        when(postRepository.findAllById(Set.of(availablePostId, unavailablePostId, deletedPostId, missingPostId)))
                .thenReturn(List.of(availablePost, unavailablePost, deletedPost));
        when(memberRepository.findByAccountIdAndStatus(viewerId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(membership));
        when(roomRepository.findAllById(Set.of(allowedChannelId, secretChannelId)))
                .thenReturn(List.of(allowedChannel, secretChannel));
        when(projectAccessService.findProjectAccessSnapshot(projectId, viewerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, viewerId, ProjectRole.MEMBER, false)));
        when(accountQueryService.findAccountSummariesByIds(Set.of(authorId)))
                .thenReturn(Map.of(authorId, new AccountSummary(authorId, "Gia Nguyen", "gia@go.test", null, true)));

        Map<UUID, ChatSharedPostPreviewResponse> previews = query.resolvePreviews(
                Set.of(availablePostId, unavailablePostId, deletedPostId, missingPostId), viewerId);

        ChatSharedPostPreviewResponse avail = previews.get(availablePostId);
        assertThat(avail.status()).isEqualTo(SharedPostStatus.AVAILABLE);
        assertThat(avail.channelName()).isEqualTo("General");
        assertThat(avail.authorDisplayName()).isEqualTo("Gia Nguyen");
        assertThat(avail.contentPreview().codePointCount(0, avail.contentPreview().length())).isEqualTo(200);

        ChatSharedPostPreviewResponse unavail = previews.get(unavailablePostId);
        assertThat(unavail.status()).isEqualTo(SharedPostStatus.UNAVAILABLE);
        assertThat(unavail.title()).isNull();
        assertThat(unavail.contentPreview()).isNull();

        ChatSharedPostPreviewResponse del = previews.get(deletedPostId);
        assertThat(del.status()).isEqualTo(SharedPostStatus.DELETED);
        assertThat(del.title()).isNull();

        assertThat(previews.get(missingPostId).status()).isEqualTo(SharedPostStatus.UNAVAILABLE);
    }
}
