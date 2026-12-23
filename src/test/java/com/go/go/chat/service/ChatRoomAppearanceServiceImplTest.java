package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatRoomAppearanceResponse;
import com.go.go.chat.dto.UpdateChatRoomAppearanceRequest;
import com.go.go.chat.entities.ChatRoomAppearance;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatBubbleMotion;
import com.go.go.chat.enums.ChatBubbleStyle;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.enums.ChatWallpaperType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatRoomAppearanceServiceImplTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatMessageService chatMessageService;

    @Mock
    private ChatAttachmentService chatAttachmentService;

    @Mock
    private ChatRoomMetadataCacheService roomMetadataCacheService;

    @Mock
    private ChatRealtimePublisher chatRealtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    @Mock
    private ObjectProvider<ChatAttachmentService> attachmentServiceProvider;

    @Mock
    private ObjectProvider<ChatRoomMetadataCacheService> cacheServiceProvider;

    @Mock
    private ObjectProvider<ChatRealtimePublisher> realtimePublisherProvider;

    private ChatRoomAppearanceServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(attachmentServiceProvider.getIfAvailable()).thenReturn(chatAttachmentService);
        lenient().when(cacheServiceProvider.getIfAvailable()).thenReturn(roomMetadataCacheService);
        lenient().when(realtimePublisherProvider.getIfAvailable()).thenReturn(chatRealtimePublisher);
        service = new ChatRoomAppearanceServiceImpl(
                chatAccessPolicy,
                chatRoomRepository,
                chatMessageService,
                attachmentServiceProvider,
                cacheServiceProvider,
                realtimePublisherProvider,
                chatMetrics);
    }

    @Test
    void getRoomAppearance_returnsDefaultWhenNeverCustomized() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        ChatRoomAppearanceResponse response = service.getRoomAppearance(roomId, callerId);

        assertThat(response.roomId()).isEqualTo(roomId);
        assertThat(response.wallpaperType()).isEqualTo(ChatWallpaperType.NONE);
        assertThat(response.bubbleStyle()).isEqualTo(ChatBubbleStyle.SOLID);
        assertThat(response.bubbleMotion()).isEqualTo(ChatBubbleMotion.SLIDE);
        assertThat(response.wallpaperUrl()).isNull();
    }

    @Test
    void updateRoomAppearance_presetSavesRecordsSystemEventAndBroadcastsToRoom() {
        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.GROUP, projectId);
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        UpdateChatRoomAppearanceRequest request = new UpdateChatRoomAppearanceRequest(
                ChatWallpaperType.PRESET,
                "ocean-breeze",
                null,
                null,
                null,
                25,
                4,
                ChatBubbleStyle.GLASS,
                ChatBubbleMotion.BOUNCE);

        ChatRoomAppearanceResponse response = service.updateRoomAppearance(roomId, callerId, request);

        assertThat(response.wallpaperType()).isEqualTo(ChatWallpaperType.PRESET);
        assertThat(response.wallpaperPresetId()).isEqualTo("ocean-breeze");
        assertThat(response.wallpaperOverlayOpacity()).isEqualTo(25);
        assertThat(response.wallpaperBlurPx()).isEqualTo(4);
        assertThat(response.bubbleStyle()).isEqualTo(ChatBubbleStyle.GLASS);
        assertThat(response.bubbleMotion()).isEqualTo(ChatBubbleMotion.BOUNCE);
        assertThat(response.updatedByAccountId()).isEqualTo(callerId);

        verify(chatRoomRepository).save(chatRoom);
        verify(roomMetadataCacheService).invalidate(roomId);
        verify(chatMessageService)
                .recordSystemEvent(
                        eq(roomId),
                        eq(projectId),
                        eq(callerId),
                        eq(ChatSystemEventType.ROOM_APPEARANCE_UPDATED),
                        eq(null),
                        any(Instant.class));

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(chatRealtimePublisher).publishToRoom(eq(roomId), eq(projectId), eventCaptor.capture());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo(ChatEventType.ROOM_APPEARANCE_UPDATED);
    }

    @Test
    void updateRoomAppearance_customWallpaperAttachesAndNormalizesDerivedAccentColor() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));
        when(chatAttachmentService.resolveAttachmentDownloadUrls(List.of(attachmentId)))
                .thenReturn(Map.of(attachmentId, "https://s3.example.com/wallpaper.png"));

        UpdateChatRoomAppearanceRequest request = new UpdateChatRoomAppearanceRequest(
                ChatWallpaperType.CUSTOM,
                null,
                attachmentId,
                "#2563eb",
                true,
                30,
                6,
                ChatBubbleStyle.GLASS,
                ChatBubbleMotion.FADE);

        ChatRoomAppearanceResponse response = service.updateRoomAppearance(roomId, callerId, request);

        assertThat(response.wallpaperType()).isEqualTo(ChatWallpaperType.CUSTOM);
        assertThat(response.wallpaperAttachmentId()).isEqualTo(attachmentId);
        assertThat(response.wallpaperUrl()).isEqualTo("https://s3.example.com/wallpaper.png");
        assertThat(response.derivedAccentColor()).isEqualTo("#2563EB");
        assertThat(response.wallpaperIsDark()).isTrue();
        verify(chatAttachmentService).attachRoomWallpaper(roomId, callerId, attachmentId);
    }

    @Test
    void updateRoomAppearance_rejectsUnsupportedPresetId() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        UpdateChatRoomAppearanceRequest request = new UpdateChatRoomAppearanceRequest(
                ChatWallpaperType.PRESET, "unknown-preset", null, null, null, 0, 0, null, null);

        assertThatThrownBy(() -> service.updateRoomAppearance(roomId, callerId, request))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void updateRoomAppearance_rejectsInvalidHexAccentColor() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        UpdateChatRoomAppearanceRequest request = new UpdateChatRoomAppearanceRequest(
                ChatWallpaperType.CUSTOM, null, UUID.randomUUID(), "red", false, 0, 0, null, null);

        assertThatThrownBy(() -> service.updateRoomAppearance(roomId, callerId, request))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void updateRoomAppearance_rejectsChannelRoomType() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument channelRoom = createRoom(roomId, ChatRoomType.CHANNEL, UUID.randomUUID());
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(channelRoom, new ChatRoomMemberDocument(), null));

        UpdateChatRoomAppearanceRequest request = new UpdateChatRoomAppearanceRequest(
                ChatWallpaperType.NONE, null, null, null, null, 0, 0, null, null);

        assertThatThrownBy(() -> service.updateRoomAppearance(roomId, callerId, request))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void resetRoomAppearance_removesCustomWallpaperRecordsEventAndBroadcasts() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        ChatRoomAppearance existing = new ChatRoomAppearance();
        existing.setWallpaperType(ChatWallpaperType.CUSTOM);
        existing.setWallpaperAttachmentId(UUID.randomUUID());
        chatRoom.setAppearance(existing);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        ChatRoomAppearanceResponse response = service.resetRoomAppearance(roomId, callerId);

        assertThat(response.wallpaperType()).isEqualTo(ChatWallpaperType.NONE);
        assertThat(chatRoom.getAppearance()).isNull();
        verify(chatRoomRepository).save(chatRoom);
        verify(chatAttachmentService).markDeletedByTarget(ChatAttachmentTargetType.ROOM_WALLPAPER, roomId);
        verify(roomMetadataCacheService).invalidate(roomId);
        verify(chatMessageService)
                .recordSystemEvent(
                        eq(roomId),
                        eq(null),
                        eq(callerId),
                        eq(ChatSystemEventType.ROOM_APPEARANCE_RESET),
                        eq(null),
                        any(Instant.class));
        verify(chatRealtimePublisher).publishToRoom(eq(roomId), eq(null), any(ChatEventPayload.class));
    }

    @Test
    void resetRoomAppearance_isNoOpWhenAlreadyDefault() {
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        ChatRoomDocument chatRoom = createRoom(roomId, ChatRoomType.DM, null);
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, new ChatRoomMemberDocument(), null));

        ChatRoomAppearanceResponse response = service.resetRoomAppearance(roomId, callerId);

        assertThat(response.wallpaperType()).isEqualTo(ChatWallpaperType.NONE);
        verify(chatRoomRepository, never()).save(any());
        verify(chatMessageService, never()).recordSystemEvent(any(), any(), any(), any(), any(), any());
        verify(chatRealtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    private ChatRoomDocument createRoom(UUID roomId, ChatRoomType roomType, UUID projectId) {
        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setRoomType(roomType);
        chatRoom.setProjectId(projectId);
        return chatRoom;
    }
}
