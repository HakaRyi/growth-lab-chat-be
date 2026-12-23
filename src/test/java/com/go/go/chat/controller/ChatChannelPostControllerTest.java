package com.go.go.chat.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.dto.ChatChannelPostCreateRequest;
import com.go.go.chat.dto.ChatChannelPostPageResponse;
import com.go.go.chat.dto.ChatChannelPostReactionRequest;
import com.go.go.chat.dto.ChatChannelPostReactionResponse;
import com.go.go.chat.dto.ChatChannelPostResponse;
import com.go.go.chat.dto.ChatChannelPostShareRequest;
import com.go.go.chat.dto.ChatChannelPostShareResponse;
import com.go.go.chat.dto.ChatChannelPostUpdateRequest;
import com.go.go.chat.enums.ChatPostReactionType;
import com.go.go.chat.service.ChatChannelPostService;
import com.go.go.chat.service.ChatChannelPostService.PostCreateResult;
import com.go.go.chat.service.ChatChannelPostService.PostShareResult;
import com.go.go.common.ErrorCode;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.GlobalExceptionHandler;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatChannelPostControllerTest {

    private final ChatChannelPostService postService = mock(ChatChannelPostService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);

    private UUID projectId;
    private UUID channelId;
    private UUID postId;
    private UUID actorId;
    private UUID clientPostId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ProjectChatChannelPostController(postService, accountResolver),
                        new GlobalChatChannelPostController(postService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        projectId = UUID.randomUUID();
        channelId = UUID.randomUUID();
        postId = UUID.randomUUID();
        actorId = UUID.randomUUID();
        clientPostId = UUID.randomUUID();
        when(accountResolver.requireAccountId(any())).thenReturn(actorId);
    }

    @Test
    void projectPostCreateReturns201WhenNewAnd200OnRetry() throws Exception {
        ChatChannelPostResponse post = samplePost(projectId, false);
        ChatChannelPostCreateRequest expected = new ChatChannelPostCreateRequest(
                clientPostId, "Sprint 3", ChatPostCategory.ANNOUNCEMENT, "Ready for review");
        when(postService.createProjectPost(eq(projectId), eq(channelId), eq(actorId), eq(expected)))
                .thenReturn(new PostCreateResult(post, true))
                .thenReturn(new PostCreateResult(post, false));

        String payload = """
                {
                  "clientPostId": "%s",
                  "title": "Sprint 3",
                  "postCategory": "ANNOUNCEMENT",
                  "content": "Ready for review"
                }
                """.formatted(clientPostId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts", projectId, channelId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.postId").value(postId.toString()))
                .andExpect(jsonPath("$.data.postCategory").value("ANNOUNCEMENT"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts", projectId, channelId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.postId").value(postId.toString()));
    }

    @Test
    void rejectsMissingClientPostIdOrInvalidReactionWith400() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts", projectId, channelId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Missing clientPostId\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(put("/api/v1/chat/channels/{channelId}/posts/{postId}/reactions/me", channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        verifyNoInteractions(postService);
    }

    @Test
    void projectPostCrudReactionAndShareEndpointsWork() throws Exception {
        UUID targetRoomId = UUID.randomUUID();
        UUID shareKey = UUID.randomUUID();
        ChatChannelPostResponse post = samplePost(projectId, false);
        ChatChannelPostResponse deletedPost = samplePost(projectId, true);

        when(postService.listProjectPosts(projectId, channelId, actorId, "cur-1", 10))
                .thenReturn(new ChatChannelPostPageResponse(List.of(post), "cur-2"));
        when(postService.getProjectPost(projectId, channelId, postId, actorId))
                .thenReturn(post);
        when(postService.updateProjectPost(
                        eq(projectId),
                        eq(channelId),
                        eq(postId),
                        eq(actorId),
                        eq(new ChatChannelPostUpdateRequest("Updated", ChatPostCategory.GENERAL, "New body"))))
                .thenReturn(post);
        when(postService.deleteProjectPost(projectId, channelId, postId, actorId))
                .thenReturn(deletedPost);
        when(postService.upsertProjectPostReaction(
                        eq(projectId),
                        eq(channelId),
                        eq(postId),
                        eq(actorId),
                        eq(new ChatChannelPostReactionRequest(ChatPostReactionType.HEART))))
                .thenReturn(new ChatChannelPostReactionResponse(
                        postId, Map.of(ChatPostReactionType.HEART, 1L), ChatPostReactionType.HEART));
        when(postService.shareProjectPost(
                        eq(projectId),
                        eq(channelId),
                        eq(postId),
                        eq(actorId),
                        eq(new ChatChannelPostShareRequest(shareKey, targetRoomId, "FYI"))))
                .thenReturn(new PostShareResult(
                        new ChatChannelPostShareResponse(targetRoomId, "CHANNEL", UUID.randomUUID(), null), true));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts", projectId, channelId)
                        .param("before", "cur-1")
                        .param("size", "10")
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextCursor").value("cur-2"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}",
                        projectId, channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.postId").value(postId.toString()));

        mockMvc.perform(patch("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}",
                        projectId, channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Updated\",\"postCategory\":\"GENERAL\",\"content\":\"New body\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}/reactions/me",
                        projectId, channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reactionType\":\"HEART\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.myReaction").value("HEART"));

        mockMvc.perform(delete("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}/reactions/me",
                        projectId, channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNoContent());
        verify(postService).removeProjectPostReaction(projectId, channelId, postId, actorId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}/shares",
                        projectId, channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientShareId\":\"" + shareKey + "\",\"targetRoomId\":\"" + targetRoomId
                                + "\",\"comment\":\"FYI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.targetRoomType").value("CHANNEL"));

        mockMvc.perform(delete("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}",
                        projectId, channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
    }

    @Test
    void globalPostShareAndErrorMappingWork() throws Exception {
        UUID dmRoomId = UUID.randomUUID();
        UUID shareKey = UUID.randomUUID();
        ChatChannelPostResponse globalPost = samplePost(null, false);

        when(postService.listGlobalPosts(channelId, actorId, null, null))
                .thenReturn(new ChatChannelPostPageResponse(List.of(globalPost), null));
        when(postService.shareGlobalPost(
                        eq(channelId),
                        eq(postId),
                        eq(actorId),
                        eq(new ChatChannelPostShareRequest(shareKey, dmRoomId, null))))
                .thenReturn(new PostShareResult(
                        new ChatChannelPostShareResponse(dmRoomId, "DM", null, UUID.randomUUID()), true))
                .thenReturn(new PostShareResult(
                        new ChatChannelPostShareResponse(dmRoomId, "DM", null, UUID.randomUUID()), false));
        when(postService.updateGlobalPost(eq(channelId), eq(postId), eq(actorId), any()))
                .thenThrow(new BusinessConflictException(ErrorCode.CHANNEL_POST_DELETED, "Deleted post"));
        when(postService.shareProjectPost(eq(projectId), eq(channelId), eq(postId), eq(actorId), any()))
                .thenThrow(new AppException(ErrorCode.VALIDATION_FAILED, "Cross-project share blocked"));

        mockMvc.perform(get("/api/v1/chat/channels/{channelId}/posts", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].projectId").isEmpty());

        String sharePayload = "{\"clientShareId\":\"" + shareKey + "\",\"targetRoomId\":\"" + dmRoomId + "\"}";
        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/posts/{postId}/shares", channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sharePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.targetRoomType").value("DM"));

        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/posts/{postId}/shares", channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sharePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetRoomType").value("DM"));

        mockMvc.perform(patch("/api/v1/chat/channels/{channelId}/posts/{postId}", channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Edit\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CHANNEL_POST_DELETED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}/shares",
                        projectId, channelId, postId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sharePayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void searchAndPinEndpointsRouteAndMapErrorsCleanly() throws Exception {
        ChatChannelPostResponse pinnedPost = new ChatChannelPostResponse(
                postId,
                channelId,
                projectId,
                actorId,
                "Gia Nguyen",
                null,
                clientPostId,
                "Release Checklist",
                ChatPostCategory.ANNOUNCEMENT,
                "Verify prod env",
                null,
                Map.of(),
                null,
                0L,
                false,
                null,
                null,
                null,
                Instant.now(),
                List.of(),
                List.of(),
                false,
                Instant.now(),
                actorId);

        when(postService.searchProjectChannelPosts(projectId, channelId, actorId, "release", 10))
                .thenReturn(List.of(pinnedPost));
        when(postService.searchGlobalChannelPosts(channelId, actorId, "release", null))
                .thenReturn(List.of(pinnedPost));
        when(postService.listPinnedProjectChannelPosts(projectId, channelId, actorId))
                .thenReturn(List.of(pinnedPost));
        when(postService.listPinnedGlobalChannelPosts(channelId, actorId))
                .thenReturn(List.of(pinnedPost));
        when(postService.pinProjectChannelPost(projectId, channelId, postId, actorId))
                .thenReturn(pinnedPost);
        when(postService.unpinGlobalChannelPost(channelId, postId, actorId))
                .thenReturn(samplePost(null, false));
        when(postService.pinGlobalChannelPost(channelId, postId, actorId))
                .thenThrow(new BusinessConflictException(ErrorCode.PIN_LIMIT_REACHED, "Pin limit reached"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/search",
                        projectId, channelId)
                        .param("q", "release")
                        .param("limit", "10")
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].postId").value(postId.toString()));

        mockMvc.perform(get("/api/v1/chat/channels/{channelId}/posts/search", channelId)
                        .param("q", "release")
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].title").value("Release Checklist"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/pinned",
                        projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].pinnedBy").value(actorId.toString()));

        mockMvc.perform(get("/api/v1/chat/channels/{channelId}/posts/pinned", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].pinnedAt").isNotEmpty());

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts/{postId}/pin",
                        projectId, channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pinnedBy").value(actorId.toString()));

        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/posts/{postId}/pin", channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PIN_LIMIT_REACHED"));

        mockMvc.perform(delete("/api/v1/chat/channels/{channelId}/posts/{postId}/pin", channelId, postId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pinnedAt").isEmpty());
    }

    private ChatChannelPostResponse samplePost(UUID scopeProjectId, boolean deleted) {
        return new ChatChannelPostResponse(
                postId,
                channelId,
                scopeProjectId,
                actorId,
                "Gia Nguyen",
                null,
                clientPostId,
                deleted ? null : "Sprint 3",
                deleted ? null : ChatPostCategory.ANNOUNCEMENT,
                deleted ? null : "Ready for review",
                null,
                Map.of(),
                null,
                0L,
                deleted,
                null,
                deleted ? Instant.now() : null,
                deleted ? actorId : null,
                Instant.now());
    }
}
