package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.SendChatMessageGifRequest;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageGif;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidator;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatGifMessageUnitTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatMessageValidator chatMessageValidator;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatMessageReactionRepository chatMessageReactionRepository;

    @Mock
    private ChatRoomSequenceRepository chatRoomSequenceRepository;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    private ChatMessageService chatMessageService;

    private UUID roomId;
    private UUID callerId;
    private ChatRoomDocument directRoom;
    private ChatRoomMemberDocument callerMember;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        chatMessageService = new ChatMessageServiceImpl(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                new ChatLastActivityService(chatRoomSequenceRepository),
                accountQueryService,
                publisherProvider,
                chatMetrics,
                null,
                null,
                null,
                null);

        roomId = UUID.randomUUID();
        callerId = UUID.randomUUID();

        directRoom = new ChatRoomDocument();
        directRoom.setId(roomId);
        directRoom.setRoomType(ChatRoomType.DM);

        callerMember = new ChatRoomMemberDocument();
        callerMember.setRoomId(roomId);
        callerMember.setAccountId(callerId);
        callerMember.setRoomRole(ChatRoomRole.MEMBER);
        callerMember.setStatus(ChatMemberStatus.ACTIVE);
        callerMember.setVisibleFromSeq(0L);

        lenient()
                .when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(directRoom, callerMember, null));
        lenient()
                .when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerId, new AccountSummary(callerId, "Tester", "tester@go.local", null, true)));
    }

    @Test
    void sendMessage_withValidGiphyGif_savesGifAndRecordsLastActivityKindGif() {
        UUID clientMessageId = UUID.randomUUID();
        SendChatMessageGifRequest gifPayload = new SendChatMessageGifRequest(
                "cat123",
                "  Dancing Cat  ",
                "https://media2.giphy.com/media/cat123/200w.gif",
                "https://media2.giphy.com/media/cat123/100w.gif",
                200,
                160);
        SendChatMessageRequest sendRequest = new SendChatMessageRequest(
                clientMessageId, null, null, null, null, null, gifPayload);

        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(7L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageResult result = chatMessageService.sendMessage(roomId, callerId, sendRequest);

        assertThat(result.created()).isTrue();
        ChatMessageResponse response = result.message();
        assertThat(response.content()).isNull();
        assertThat(response.gif()).isNotNull();
        assertThat(response.gif().provider()).isEqualTo("GIPHY");
        assertThat(response.gif().gifId()).isEqualTo("cat123");
        assertThat(response.gif().title()).isEqualTo("Dancing Cat");
        assertThat(response.gif().url()).isEqualTo("https://media2.giphy.com/media/cat123/200w.gif");
        assertThat(response.gif().previewUrl()).isEqualTo("https://media2.giphy.com/media/cat123/100w.gif");
        assertThat(response.gif().width()).isEqualTo(200);
        assertThat(response.gif().height()).isEqualTo(160);

        ArgumentCaptor<ChatRoomDocument.LastActivity> activityCaptor =
                ArgumentCaptor.forClass(ChatRoomDocument.LastActivity.class);
        verify(chatRoomSequenceRepository).recordLastActivityForSeq(eq(roomId), eq(7L), activityCaptor.capture());
        assertThat(activityCaptor.getValue().getKind()).isEqualTo("GIF");
        assertThat(activityCaptor.getValue().getPreviewText()).isNull();
    }

    @Test
    void sendMessage_withNonGiphyOrHttpUrl_throwsFieldValidationException() {
        SendChatMessageRequest nonGiphyHostRequest = new SendChatMessageRequest(
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                new SendChatMessageGifRequest(
                        "bad1", "Bad", "https://evil.example.com/bad.gif", null, 200, 200));

        assertThatThrownBy(() -> chatMessageService.sendMessage(roomId, callerId, nonGiphyHostRequest))
                .isInstanceOf(FieldValidationException.class);

        SendChatMessageRequest insecureSchemeRequest = new SendChatMessageRequest(
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                new SendChatMessageGifRequest(
                        "bad2", "Bad", "http://media.giphy.com/media/bad2/200w.gif", null, 200, 200));

        assertThatThrownBy(() -> chatMessageService.sendMessage(roomId, callerId, insecureSchemeRequest))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void sendMessage_withGifCombinedWithTextOrAttachments_throwsFieldValidationException() {
        SendChatMessageGifRequest gifPayload = new SendChatMessageGifRequest(
                "cat123", "Cat", "https://media.giphy.com/media/cat123/200w.gif", null, 200, 200);

        SendChatMessageRequest gifWithTextRequest = new SendChatMessageRequest(
                UUID.randomUUID(), "hello", null, null, null, null, gifPayload);
        assertThatThrownBy(() -> chatMessageService.sendMessage(roomId, callerId, gifWithTextRequest))
                .isInstanceOf(FieldValidationException.class);

        SendChatMessageRequest gifWithAttachmentRequest = new SendChatMessageRequest(
                UUID.randomUUID(), null, null, List.of(UUID.randomUUID()), null, null, gifPayload);
        assertThatThrownBy(() -> chatMessageService.sendMessage(roomId, callerId, gifWithAttachmentRequest))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void updateMessage_onGifMessage_throwsBusinessConflict() {
        UUID messageId = UUID.randomUUID();
        ChatMessageDocument gifMessage = buildSavedGifMessage(messageId, UUID.randomUUID(), 5L);

        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(gifMessage));
        when(chatAccessPolicy.requireCanEditMessage(roomId, gifMessage, callerId))
                .thenReturn(new AuthorizedRoomContext(directRoom, callerMember, null));

        assertThatThrownBy(() ->
                        chatMessageService.updateMessage(roomId, messageId, callerId, new UpdateChatMessageRequest("hi")))
                .isInstanceOf(BusinessConflictException.class);
    }

    @Test
    void revokeMessage_andReplyPreview_andIdempotentRetry_workForGifMessages() {
        UUID gifMessageId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();
        ChatMessageDocument gifMessage = buildSavedGifMessage(gifMessageId, clientMessageId, 5L);

        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.of(gifMessage));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, gifMessageId))
                .thenReturn(List.of());

        SendMessageResult retryResult = chatMessageService.sendMessage(
                roomId,
                callerId,
                new SendChatMessageRequest(
                        clientMessageId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        new SendChatMessageGifRequest(
                                "cat123", "Cat", "https://media.giphy.com/media/cat123/200w.gif", null, 200, 150)));
        assertThat(retryResult.created()).isFalse();
        assertThat(retryResult.message().gif()).isNotNull();

        UUID replyClientId = UUID.randomUUID();
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, replyClientId))
                .thenReturn(Optional.empty());
        when(chatMessageRepository.findByIdAndRoomId(gifMessageId, roomId)).thenReturn(Optional.of(gifMessage));
        when(chatMessageValidator.validateAndNormalizeContent("Nice!")).thenReturn("Nice!");
        when(chatMessageValidator.validateAndNormalizeMentions(any(), any(), any(), eq(false), any()))
                .thenReturn(List.of());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(6L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageResult replyResult = chatMessageService.sendMessage(
                roomId,
                callerId,
                new SendChatMessageRequest(replyClientId, "Nice!", gifMessageId));
        assertThat(replyResult.message().replyTo()).isNotNull();
        assertThat(replyResult.message().replyTo().contentPreview()).isEqualTo("[GIF]");

        when(chatAccessPolicy.requireCanRevokeMessage(roomId, gifMessage, callerId))
                .thenReturn(new AuthorizedRoomContext(directRoom, callerMember, null));
        ChatMessageResponse revokedResponse = chatMessageService.revokeMessage(roomId, gifMessageId, callerId);
        assertThat(revokedResponse.revoked()).isTrue();
        assertThat(revokedResponse.gif()).isNull();
    }

    private ChatMessageDocument buildSavedGifMessage(UUID messageId, UUID clientMessageId, long seq) {
        ChatMessageDocument gifMessage = new ChatMessageDocument();
        gifMessage.setId(messageId);
        gifMessage.setRoomId(roomId);
        gifMessage.setSenderAccountId(callerId);
        gifMessage.setSeq(seq);
        gifMessage.setClientMessageId(clientMessageId);
        gifMessage.setGif(new ChatMessageGif(
                "GIPHY",
                "cat123",
                "Cat",
                "https://media.giphy.com/media/cat123/200w.gif",
                "https://media.giphy.com/media/cat123/100w.gif",
                200,
                150));
        gifMessage.setCreatedAt(Instant.now());
        return gifMessage;
    }
}
