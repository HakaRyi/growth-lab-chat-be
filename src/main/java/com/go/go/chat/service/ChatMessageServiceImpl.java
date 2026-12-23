package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatMessageGifResponse;
import com.go.go.chat.contract.ChatMessageReplyPreviewResponse;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.contract.ChatMessageSentEvent;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.dto.ChatHideMessageResponse;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.ChatSharedLinkResponse;
import com.go.go.chat.dto.SendChatMessageGifRequest;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageGif;
import com.go.go.chat.entities.ChatMessageReactionDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.messaging.ChatMessageEventPublisher;
import com.go.go.chat.messaging.ChatMessageOutboxEventFactory;
import com.go.go.chat.messaging.ChatMessagingConventions;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidator;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.RabbitMessagingProperties;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.ResourceNotFoundException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;

/** Handles idempotent message creation, atomic sequence allocation, and realtime broadcast. */
@Slf4j
@Service
public class ChatMessageServiceImpl implements ChatMessageService {

    private static final int MAX_REPLY_PREVIEW_CODE_POINTS = 160;
    private static final String URL_REGEX = "https?://[^\\s<>\"'\\)]+";
    private static final Pattern URL_PATTERN = Pattern.compile(URL_REGEX, Pattern.CASE_INSENSITIVE);
    private static final int MAX_SEARCH_QUERY_LENGTH = 100;
    private static final int DEFAULT_SEARCH_LIMIT = 20;
    private static final int MAX_SEARCH_LIMIT = 50;
    private static final int DEFAULT_LINKS_LIMIT = 50;
    private static final int MAX_LINKS_LIMIT = 100;
    private static final int MAX_PINNED_MESSAGES_PER_ROOM = 5;
    private static final int MAX_GIF_ID_LENGTH = 128;
    private static final int MAX_GIF_TITLE_LENGTH = 200;
    private static final int MAX_GIF_DIMENSION_PX = 4096;
    private static final String GIF_PROVIDER_GIPHY = "GIPHY";
    private static final String NOTIFICATION_EVENT_MENTION = "CHAT_MENTION";
    private static final String NOTIFICATION_TARGET_MESSAGE = "CHAT_MESSAGE";

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatMessageValidator chatMessageValidator;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatMessageReactionRepository chatMessageReactionRepository;
    private final ChatRoomSequenceRepository chatRoomSequenceRepository;
    private final ChatLastActivityService chatLastActivityService;
    private final AccountQueryService accountQueryService;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final ChatMetrics chatMetrics;
    private final ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider;
    private final ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider;
    private final ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider;
    private final ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider;
    private final ObjectProvider<ChatMessageEventPublisher> chatMessageEventPublisherProvider;
    private final ObjectProvider<RabbitMessagingProperties> rabbitMessagingPropertiesProvider;
    private final ObjectProvider<ChatOutboxService> chatOutboxServiceProvider;
    private final ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider;

    public ChatMessageServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatMessageValidator chatMessageValidator,
            ChatMessageRepository chatMessageRepository,
            ChatMessageReactionRepository chatMessageReactionRepository,
            ChatRoomSequenceRepository chatRoomSequenceRepository,
            ChatLastActivityService chatLastActivityService,
            AccountQueryService accountQueryService,
            ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider,
            ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider) {
        this(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                chatLastActivityService,
                accountQueryService,
                chatRealtimePublisherProvider,
                chatMetrics,
                postPreviewQueryProvider,
                chatRoomMemberRepositoryProvider,
                chatAttachmentServiceProvider,
                applicationEventPublisherProvider,
                null,
                null,
                null,
                null);
    }

    public ChatMessageServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatMessageValidator chatMessageValidator,
            ChatMessageRepository chatMessageRepository,
            ChatMessageReactionRepository chatMessageReactionRepository,
            ChatRoomSequenceRepository chatRoomSequenceRepository,
            ChatLastActivityService chatLastActivityService,
            AccountQueryService accountQueryService,
            ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider,
            ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider,
            ObjectProvider<ChatMessageEventPublisher> chatMessageEventPublisherProvider) {
        this(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                chatLastActivityService,
                accountQueryService,
                chatRealtimePublisherProvider,
                chatMetrics,
                postPreviewQueryProvider,
                chatRoomMemberRepositoryProvider,
                chatAttachmentServiceProvider,
                applicationEventPublisherProvider,
                chatMessageEventPublisherProvider,
                null,
                null,
                null);
    }

    public ChatMessageServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatMessageValidator chatMessageValidator,
            ChatMessageRepository chatMessageRepository,
            ChatMessageReactionRepository chatMessageReactionRepository,
            ChatRoomSequenceRepository chatRoomSequenceRepository,
            ChatLastActivityService chatLastActivityService,
            AccountQueryService accountQueryService,
            ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider,
            ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider,
            ObjectProvider<ChatMessageEventPublisher> chatMessageEventPublisherProvider,
            ObjectProvider<RabbitMessagingProperties> rabbitMessagingPropertiesProvider) {
        this(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                chatLastActivityService,
                accountQueryService,
                chatRealtimePublisherProvider,
                chatMetrics,
                postPreviewQueryProvider,
                chatRoomMemberRepositoryProvider,
                chatAttachmentServiceProvider,
                applicationEventPublisherProvider,
                chatMessageEventPublisherProvider,
                rabbitMessagingPropertiesProvider,
                null,
                null);
    }

    public ChatMessageServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatMessageValidator chatMessageValidator,
            ChatMessageRepository chatMessageRepository,
            ChatMessageReactionRepository chatMessageReactionRepository,
            ChatRoomSequenceRepository chatRoomSequenceRepository,
            ChatLastActivityService chatLastActivityService,
            AccountQueryService accountQueryService,
            ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider,
            ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider,
            ObjectProvider<ChatMessageEventPublisher> chatMessageEventPublisherProvider,
            ObjectProvider<RabbitMessagingProperties> rabbitMessagingPropertiesProvider,
            ObjectProvider<ChatOutboxService> chatOutboxServiceProvider) {
        this(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                chatLastActivityService,
                accountQueryService,
                chatRealtimePublisherProvider,
                chatMetrics,
                postPreviewQueryProvider,
                chatRoomMemberRepositoryProvider,
                chatAttachmentServiceProvider,
                applicationEventPublisherProvider,
                chatMessageEventPublisherProvider,
                rabbitMessagingPropertiesProvider,
                chatOutboxServiceProvider,
                null);
    }

    @Autowired
    public ChatMessageServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatMessageValidator chatMessageValidator,
            ChatMessageRepository chatMessageRepository,
            ChatMessageReactionRepository chatMessageReactionRepository,
            ChatRoomSequenceRepository chatRoomSequenceRepository,
            ChatLastActivityService chatLastActivityService,
            AccountQueryService accountQueryService,
            ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatChannelPostPreviewQuery> postPreviewQueryProvider,
            ObjectProvider<ChatRoomMemberRepository> chatRoomMemberRepositoryProvider,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider,
            ObjectProvider<ChatMessageEventPublisher> chatMessageEventPublisherProvider,
            ObjectProvider<RabbitMessagingProperties> rabbitMessagingPropertiesProvider,
            ObjectProvider<ChatOutboxService> chatOutboxServiceProvider,
            ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider) {
        this.chatAccessPolicy = chatAccessPolicy;
        this.chatMessageValidator = chatMessageValidator;
        this.chatMessageRepository = chatMessageRepository;
        this.chatMessageReactionRepository = chatMessageReactionRepository;
        this.chatRoomSequenceRepository = chatRoomSequenceRepository;
        this.chatLastActivityService = chatLastActivityService;
        this.accountQueryService = accountQueryService;
        this.chatRealtimePublisherProvider = chatRealtimePublisherProvider;
        this.chatMetrics = chatMetrics;
        this.postPreviewQueryProvider = postPreviewQueryProvider;
        this.chatRoomMemberRepositoryProvider = chatRoomMemberRepositoryProvider;
        this.chatAttachmentServiceProvider = chatAttachmentServiceProvider;
        this.applicationEventPublisherProvider = applicationEventPublisherProvider;
        this.chatMessageEventPublisherProvider = chatMessageEventPublisherProvider;
        this.rabbitMessagingPropertiesProvider = rabbitMessagingPropertiesProvider;
        this.chatOutboxServiceProvider = chatOutboxServiceProvider;
        this.chatRateLimitServiceProvider = chatRateLimitServiceProvider;
    }

    /**
     * Sends a message into a room with clientMessageId idempotency and monotonic atomic sequence allocation.
     */
    @Override
    public SendMessageResult sendMessage(
            UUID roomId, UUID senderAccountId, SendChatMessageRequest sendMessageRequest) {
        if (sendMessageRequest == null || sendMessageRequest.clientMessageId() == null) {
            throw new FieldValidationException("clientMessageId", "clientMessageId is required");
        }
        ChatRateLimitService.enforceIfAvailable(
                chatRateLimitServiceProvider, ChatRateLimitAction.MESSAGE_SEND, senderAccountId);

        AuthorizedRoomContext roomAccess = chatAccessPolicy.requireCanSendMessage(roomId, senderAccountId);
        boolean hasAttachments =
                sendMessageRequest.attachmentIds() != null && !sendMessageRequest.attachmentIds().isEmpty();
        boolean hasGif = sendMessageRequest.gif() != null;
        boolean shouldMentionAll = sendMessageRequest.isMentionAllEnabled();
        boolean hasMentionedUsers = sendMessageRequest.mentionedAccountIds() != null
                && !sendMessageRequest.mentionedAccountIds().isEmpty();

        ChatMessageGif validatedGif = null;
        String messageContent;
        if (hasGif) {
            if (sendMessageRequest.content() != null && !sendMessageRequest.content().isBlank()) {
                throw new FieldValidationException("content", "GIF messages cannot include text content");
            }
            if (hasAttachments) {
                throw new FieldValidationException("attachmentIds", "GIF messages cannot include file attachments");
            }
            if (shouldMentionAll || hasMentionedUsers) {
                throw new FieldValidationException("gif", "GIF messages cannot include mentions");
            }
            validatedGif = validateAndNormalizeGif(sendMessageRequest.gif());
            messageContent = null;
        } else {
            messageContent = hasAttachments
                    ? chatMessageValidator.validateAndNormalizeOptionalContent(sendMessageRequest.content())
                    : chatMessageValidator.validateAndNormalizeContent(sendMessageRequest.content());
        }

        Map<UUID, ChatRoomMemberDocument> activeRoomMembersByAccountId = (!hasGif
                        && roomAccess.room().getRoomType() == ChatRoomType.GROUP
                        && (shouldMentionAll || hasMentionedUsers))
                ? loadActiveMembersByAccountId(roomId)
                : Map.of();
        List<UUID> mentionedAccountIds = hasGif
                ? List.of()
                : chatMessageValidator.validateAndNormalizeMentions(
                        roomAccess.room().getRoomType(),
                        senderAccountId,
                        sendMessageRequest.mentionedAccountIds(),
                        shouldMentionAll,
                        activeRoomMembersByAccountId.keySet());

        Optional<ChatMessageDocument> existingMessage =
                chatMessageRepository.findByRoomIdAndClientMessageId(roomId, sendMessageRequest.clientMessageId());
        if (existingMessage.isPresent()) {
            return resolveDuplicateMessage(existingMessage.get(), senderAccountId);
        }

        ChatMessageDocument replyTargetMessage = sendMessageRequest.replyToMessageId() != null
                ? loadValidReplyTarget(
                        roomId,
                        sendMessageRequest.replyToMessageId(),
                        roomAccess.member().getVisibleFromSeq(),
                        senderAccountId)
                : null;

        UUID newMessageId = UUID.randomUUID();
        ChatAttachmentService attachmentService = hasAttachments ? resolveChatAttachmentService() : null;
        if (hasAttachments && attachmentService == null) {
            throw new UnsupportedOperationException("Chat attachment service is not configured");
        }

        ChatOutboxService enabledOutboxService = resolveEnabledOutboxService();
        Instant sentAt = Instant.now();
        final ChatMessageGif persistedGif = validatedGif;

        try {
            PersistedSendOutcome sendOutcome = executeWithOutbox(enabledOutboxService, () -> {
                List<ChatAttachmentSummaryResponse> attachedFiles = hasAttachments
                        ? attachmentService.attachToTarget(
                                roomId,
                                senderAccountId,
                                ChatAttachmentTargetType.MESSAGE,
                                newMessageId,
                                sendMessageRequest.attachmentIds())
                        : List.of();
                long messageSequence = chatRoomSequenceRepository.nextSequence(roomId);

                ChatMessageDocument newMessage = new ChatMessageDocument();
                newMessage.setId(newMessageId);
                newMessage.setRoomId(roomId);
                newMessage.setProjectId(roomAccess.room().getProjectId());
                newMessage.setSenderAccountId(senderAccountId);
                newMessage.setSeq(messageSequence);
                newMessage.setClientMessageId(sendMessageRequest.clientMessageId());
                newMessage.setContent(messageContent);
                newMessage.setAttachmentIds(
                        attachedFiles.stream().map(ChatAttachmentSummaryResponse::attachmentId).toList());
                newMessage.setGif(persistedGif);
                newMessage.setMentionedAccountIds(mentionedAccountIds);
                newMessage.setMentionAll(shouldMentionAll);
                newMessage.setReplyToMessageId(replyTargetMessage != null ? replyTargetMessage.getId() : null);
                newMessage.setCreatedAt(sentAt);

                ChatMessageDocument savedMessage = chatMessageRepository.save(newMessage);
                chatRoomSequenceRepository.advanceRoomLastSeq(roomId, messageSequence, sentAt);
                chatRoomSequenceRepository.recordLastActivityForSeq(
                        roomId,
                        messageSequence,
                        ChatLastActivityService.createLastActivity(
                                savedMessage.getId(),
                                "MESSAGE",
                                senderAccountId,
                                null,
                                messageContent,
                                savedMessage.getSharedPostId() != null,
                                savedMessage.getGif() != null,
                                sentAt));
                chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, senderAccountId, messageSequence);

                enqueueIfOutboxEnabled(
                        enabledOutboxService,
                        ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                        ChatMessageOutboxEventFactory.buildMessageCreatedEnvelope(roomAccess.room(), savedMessage));
                return new PersistedSendOutcome(savedMessage, attachedFiles);
            });

            ChatMessageDocument savedMessage = sendOutcome.savedMessage();
            List<ChatAttachmentSummaryResponse> attachedFiles = sendOutcome.attachedFiles();

            Set<UUID> senderAccountIdsToLookup = new HashSet<>();
            senderAccountIdsToLookup.add(senderAccountId);
            if (replyTargetMessage != null && replyTargetMessage.getSenderAccountId() != null) {
                senderAccountIdsToLookup.add(replyTargetMessage.getSenderAccountId());
            }
            Map<UUID, AccountSummary> accountSummariesById =
                    accountQueryService.findAccountSummariesByIds(senderAccountIdsToLookup);
            ChatMessageReplyPreviewResponse replyPreview = replyTargetMessage != null
                    ? toReplyPreview(
                            replyTargetMessage,
                            accountSummariesById.get(replyTargetMessage.getSenderAccountId()),
                            senderAccountId)
                    : null;

            ChatMessageResponse chatMessageResponse = toMessageResponse(
                    savedMessage,
                    accountSummariesById.get(senderAccountId),
                    null,
                    replyPreview,
                    Map.of(),
                    null,
                    null,
                    attachedFiles);
                    
            broadcastRoomEvent(
                    ChatEventType.MESSAGE_CREATED,
                    roomId,
                    roomAccess.room().getProjectId(),
                    sentAt,
                    chatMessageResponse);
            notifyDmPeerOnNewMessage(roomAccess.room(), senderAccountId, sentAt, chatMessageResponse);
            notifyGroupMembersOnNewMessage(roomAccess.room(), senderAccountId, sentAt, chatMessageResponse);
            RabbitMessagingProperties rabbitMessagingProperties = rabbitMessagingPropertiesProvider != null
                    ? rabbitMessagingPropertiesProvider.getIfAvailable()
                    : null;
            boolean rabbitMqEnabled = rabbitMessagingProperties != null && rabbitMessagingProperties.isEnabled();
            if (!rabbitMqEnabled) {
                publishMentionNotification(
                        roomAccess.room(),
                        savedMessage,
                        senderAccountId,
                        activeRoomMembersByAccountId,
                        Set.of(),
                        savedMessage.getCreatedAt());
            }
            ApplicationEventPublisher eventPublisher = applicationEventPublisherProvider != null
                    ? applicationEventPublisherProvider.getIfAvailable()
                    : null;
            if (eventPublisher != null) {
                eventPublisher.publishEvent(
                        new ChatMessageSentEvent(roomId, roomAccess.room().getProjectId(), senderAccountId));
            }
            if (enabledOutboxService == null) {
                ChatMessageEventPublisher messageEventPublisher = chatMessageEventPublisherProvider != null
                        ? chatMessageEventPublisherProvider.getIfAvailable()
                        : null;
                if (messageEventPublisher != null) {
                    messageEventPublisher.publishMessageCreated(roomAccess.room(), savedMessage);
                }
            }
            return new SendMessageResult(chatMessageResponse, true);
        } catch (DuplicateKeyException duplicateError) {
            Optional<ChatMessageDocument> duplicateMessage =
                    chatMessageRepository.findByRoomIdAndClientMessageId(roomId, sendMessageRequest.clientMessageId());
            if (duplicateMessage.isPresent()) {
                return resolveDuplicateMessage(duplicateMessage.get(), senderAccountId);
            }
            chatMetrics.incrementDbWriteError("message_send");
            throw duplicateError;
        } catch (DataAccessException databaseError) {
            chatMetrics.incrementDbWriteError("message_send");
            throw databaseError;
        }
    }

    /**
     * Loads message history ({@code beforeSeq} or initial latest page) or reconnect backfill
     * ({@code afterSeq}) in ascending {@code seq} order, masking revoked payloads without N+1 SQL.
     */
    @Override
    public ChatMessagePageResponse getMessages(
            UUID roomId, UUID callerAccountId, Long beforeSeq, Long afterSeq, Integer requestedLimit) {
        AuthorizedRoomContext ctx = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        int limit = chatMessageValidator.validateAndResolvePageLimit(beforeSeq, afterSeq, requestedLimit);
        PageRequest pageable = PageRequest.of(0, limit);
        long visibleFromSeq = (ctx.member() != null && ctx.member().getVisibleFromSeq() != null)
                ? Math.max(0L, ctx.member().getVisibleFromSeq())
                : 0L;

        List<ChatMessageDocument> orderedDocs;
        boolean hasMore;
        Long nextBeforeSeq;

        if (afterSeq != null) {
            long effectiveAfterSeq = Math.max(afterSeq, visibleFromSeq);
            Slice<ChatMessageDocument> slice = chatMessageRepository.findVisibleAfterSeqAsc(
                    roomId, effectiveAfterSeq, callerAccountId, pageable);
            orderedDocs = slice.getContent();
            hasMore = slice.hasNext();
            nextBeforeSeq = null;
        } else {
            Slice<ChatMessageDocument> slice;
            if (beforeSeq != null) {
                if (visibleFromSeq > 0) {
                    if (beforeSeq <= visibleFromSeq) {
                        return new ChatMessagePageResponse(List.of(), null, null, false);
                    }
                    slice = chatMessageRepository.findVisibleBetweenSeq(
                            roomId, visibleFromSeq, beforeSeq, callerAccountId, pageable);
                } else {
                    slice = chatMessageRepository.findVisibleBeforeSeq(
                            roomId, beforeSeq, callerAccountId, pageable);
                }
            } else {
                slice = (visibleFromSeq > 0)
                        ? chatMessageRepository.findVisibleAfterVisibleFrom(
                                roomId, visibleFromSeq, callerAccountId, pageable)
                        : chatMessageRepository.findVisibleLatestByRoomId(
                                roomId, callerAccountId, pageable);
            }
            List<ChatMessageDocument> reversed = new ArrayList<>(slice.getContent());
            Collections.reverse(reversed);
            orderedDocs = reversed;
            hasMore = slice.hasNext();
            nextBeforeSeq = (hasMore && !orderedDocs.isEmpty()) ? orderedDocs.getFirst().getSeq() : null;
        }

        if (orderedDocs.isEmpty()) {
            return new ChatMessagePageResponse(List.of(), null, null, false);
        }

        Long lastSeqInPage = orderedDocs.getLast().getSeq();
        List<ChatMessageResponse> items =
                buildMessageResponses(roomId, orderedDocs, visibleFromSeq, callerAccountId);
        return new ChatMessagePageResponse(items, nextBeforeSeq, lastSeqInPage, hasMore);
    }

    private List<ChatMessageResponse> buildMessageResponses(
            UUID roomId,
            List<ChatMessageDocument> orderedMessages,
            long visibleFromSeq,
            UUID callerAccountId) {
        if (orderedMessages.isEmpty()) {
            return List.of();
        }
        Set<UUID> replyTargetIds = orderedMessages.stream()
                .map(ChatMessageDocument::getReplyToMessageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, ChatMessageDocument> replyTargetsById = replyTargetIds.isEmpty()
                ? Map.of()
                : chatMessageRepository.findByRoomIdAndIdIn(roomId, replyTargetIds).stream()
                        .filter(target -> visibleFromSeq <= 0 || target.getSeq() > visibleFromSeq)
                        .collect(Collectors.toMap(ChatMessageDocument::getId, Function.identity(), (a, b) -> a));

        Set<UUID> accountIds = new HashSet<>();
        for (ChatMessageDocument chatMessage : orderedMessages) {
            if (chatMessage.getSenderAccountId() != null) {
                accountIds.add(chatMessage.getSenderAccountId());
            }
            if (chatMessage.getSystemTargetAccountId() != null) {
                accountIds.add(chatMessage.getSystemTargetAccountId());
            }
        }
        for (ChatMessageDocument replyTarget : replyTargetsById.values()) {
            if (replyTarget.getSenderAccountId() != null) {
                accountIds.add(replyTarget.getSenderAccountId());
            }
        }
        Map<UUID, AccountSummary> summariesById = accountQueryService.findAccountSummariesByIds(accountIds);

        List<UUID> activeMessageIds = orderedMessages.stream()
                .filter(chatMessage -> !chatMessage.isRevoked())
                .map(ChatMessageDocument::getId)
                .toList();
        Map<UUID, List<ChatMessageReactionDocument>> reactionsByMessageId = activeMessageIds.isEmpty()
                ? Map.of()
                : chatMessageReactionRepository.findByRoomIdAndMessageIdIn(roomId, activeMessageIds).stream()
                        .collect(Collectors.groupingBy(ChatMessageReactionDocument::getMessageId));

        Map<UUID, ChatSharedPostPreviewResponse> sharedPostPreviews =
                resolveSharedPostPreviews(orderedMessages, callerAccountId);
        Map<UUID, List<ChatAttachmentSummaryResponse>> attachmentsByMessageId =
                resolveAttachmentSummaries(activeMessageIds);

        return orderedMessages.stream()
                .map(chatMessage -> {
                    ChatMessageDocument replyTarget = chatMessage.getReplyToMessageId() != null
                            ? replyTargetsById.get(chatMessage.getReplyToMessageId())
                            : null;
                    ChatMessageReplyPreviewResponse replyPreview = replyTarget != null
                            ? toReplyPreview(
                                    replyTarget,
                                    summariesById.get(replyTarget.getSenderAccountId()),
                                    callerAccountId)
                            : null;
                    List<ChatMessageReactionDocument> messageReactions = chatMessage.isRevoked()
                            ? List.of()
                            : reactionsByMessageId.getOrDefault(chatMessage.getId(), List.of());
                    Map<String, Long> reactionCounts =
                            ChatMessageReactionService.aggregateCounts(messageReactions);
                    String myReaction =
                            ChatMessageReactionService.resolveMyReaction(messageReactions, callerAccountId);
                    ChatSharedPostPreviewResponse sharedPostPreview =
                            (!chatMessage.isRevoked() && chatMessage.getSharedPostId() != null)
                                    ? sharedPostPreviews.get(chatMessage.getSharedPostId())
                                    : null;
                    List<ChatAttachmentSummaryResponse> messageAttachments = chatMessage.isRevoked()
                            ? List.of()
                            : attachmentsByMessageId.getOrDefault(chatMessage.getId(), List.of());
                    return toMessageResponse(
                            chatMessage,
                            chatMessage.getSenderAccountId() != null
                                    ? summariesById.get(chatMessage.getSenderAccountId())
                                    : null,
                            chatMessage.getSystemTargetAccountId() != null
                                    ? summariesById.get(chatMessage.getSystemTargetAccountId())
                                    : null,
                            replyPreview,
                            reactionCounts,
                            myReaction,
                            sharedPostPreview,
                            messageAttachments);
                })
                .toList();
    }

    /**
     * Searches non-revoked messages within the caller's {@code visibleFromSeq} boundary.
     */
    @Override
    public List<ChatMessageResponse> searchMessages(
            UUID roomId,
            UUID callerAccountId,
            String query,
            UUID senderAccountId,
            Instant from,
            Instant to,
            Integer limit) {
        AuthorizedRoomContext ctx = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        String trimmed = query == null ? "" : query.trim();
        boolean hasFilter = senderAccountId != null || from != null || to != null;
        if (trimmed.isEmpty() && !hasFilter) {
            throw new FieldValidationException("q", "Search query must not be blank");
        }
        if (trimmed.length() > MAX_SEARCH_QUERY_LENGTH) {
            throw new FieldValidationException(
                    "q", "Search query must be at most " + MAX_SEARCH_QUERY_LENGTH + " characters");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new FieldValidationException("from", "Start date must be before or equal to end date");
        }
        int safeLimit = clampLimit(limit, DEFAULT_SEARCH_LIMIT, MAX_SEARCH_LIMIT);
        long visibleFromSeq = resolveVisibleFromSeq(ctx);

        List<ChatMessageDocument> rawMatched;
        if (!hasFilter) {
            Slice<ChatMessageDocument> slice = chatMessageRepository.searchActiveVisibleMessages(
                    roomId, visibleFromSeq, Pattern.quote(trimmed), callerAccountId, PageRequest.of(0, safeLimit));
            rawMatched = slice.getContent();
        } else {
            String escapedRegex = trimmed.isEmpty() ? null : Pattern.quote(trimmed);
            rawMatched = chatRoomSequenceRepository.searchFilteredVisibleMessages(
                    roomId, visibleFromSeq, escapedRegex, senderAccountId, from, to, callerAccountId, safeLimit);
        }
        List<ChatMessageDocument> matchedMessages = rawMatched.stream()
                .filter(doc -> !doc.isSystemMessage())
                .toList();
        if (matchedMessages.isEmpty()) {
            return List.of();
        }
        Map<UUID, AccountSummary> summariesById = loadSenderSummaries(matchedMessages);
        Map<UUID, ChatSharedPostPreviewResponse> sharedPostPreviews =
                resolveSharedPostPreviews(matchedMessages, callerAccountId);
        List<UUID> matchedMessageIds = matchedMessages.stream().map(ChatMessageDocument::getId).toList();
        Map<UUID, List<ChatAttachmentSummaryResponse>> attachmentsByMessageId =
                resolveAttachmentSummaries(matchedMessageIds);
        return matchedMessages.stream()
                .map(chatMessage -> toMessageResponse(
                        chatMessage,
                        summariesById.get(chatMessage.getSenderAccountId()),
                        null,
                        null,
                        Map.of(),
                        null,
                        chatMessage.getSharedPostId() != null
                                ? sharedPostPreviews.get(chatMessage.getSharedPostId())
                                : null,
                        attachmentsByMessageId.getOrDefault(chatMessage.getId(), List.of())))
                .toList();
    }

    /**
     * Extracts shared HTTP/HTTPS links from non-revoked messages visible to the caller in descending {@code seq} order.
     */
    @Override
    public List<ChatSharedLinkResponse> listSharedLinks(
            UUID roomId, UUID callerAccountId, Integer limit, Long beforeSeq) {
        AuthorizedRoomContext ctx = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        int safeLimit = clampLimit(limit, DEFAULT_LINKS_LIMIT, MAX_LINKS_LIMIT);
        long visibleFromSeq = resolveVisibleFromSeq(ctx);

        Slice<ChatMessageDocument> slice = (beforeSeq != null && beforeSeq > 0L)
                ? chatMessageRepository.searchActiveVisibleMessagesBeforeSeq(
                        roomId, visibleFromSeq, beforeSeq, URL_REGEX, callerAccountId, PageRequest.of(0, safeLimit))
                : chatMessageRepository.searchActiveVisibleMessages(
                        roomId, visibleFromSeq, URL_REGEX, callerAccountId, PageRequest.of(0, safeLimit));
        List<ChatMessageDocument> matchedMessages = slice.getContent().stream()
                .filter(doc -> !doc.isSystemMessage())
                .toList();
        if (matchedMessages.isEmpty()) {
            return List.of();
        }
        Map<UUID, AccountSummary> summariesById = loadSenderSummaries(matchedMessages);
        List<ChatSharedLinkResponse> links = new ArrayList<>();
        for (ChatMessageDocument chatMessage : matchedMessages) {
            String content = chatMessage.getContent();
            if (content == null || content.isEmpty()) {
                continue;
            }
            AccountSummary sender = summariesById.get(chatMessage.getSenderAccountId());
            String senderDisplayName = sender != null ? sender.displayName() : null;
            Matcher matcher = URL_PATTERN.matcher(content);
            while (matcher.find()) {
                String cleanUrl = trimTrailingPunctuation(matcher.group());
                if (cleanUrl.isEmpty()) {
                    continue;
                }
                links.add(new ChatSharedLinkResponse(
                        chatMessage.getId(),
                        chatMessage.getSeq(),
                        cleanUrl,
                        extractDomain(cleanUrl),
                        chatMessage.getSenderAccountId(),
                        senderDisplayName,
                        chatMessage.getCreatedAt()));
                if (links.size() >= safeLimit) {
                    return links;
                }
            }
        }
        return links;
    }

    private long resolveVisibleFromSeq(AuthorizedRoomContext ctx) {
        return (ctx.member() != null && ctx.member().getVisibleFromSeq() != null)
                ? Math.max(0L, ctx.member().getVisibleFromSeq())
                : 0L;
    }

    private int clampLimit(Integer limit, int defaultValue, int maxValue) {
        if (limit == null) {
            return defaultValue;
        }
        return Math.max(1, Math.min(limit, maxValue));
    }

    private Map<UUID, AccountSummary> loadSenderSummaries(List<ChatMessageDocument> chatMessages) {
        Set<UUID> senderIds = chatMessages.stream()
                .map(ChatMessageDocument::getSenderAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return accountQueryService.findAccountSummariesByIds(senderIds);
    }

    private String trimTrailingPunctuation(String rawUrl) {
        int end = rawUrl.length();
        while (end > 0) {
            char ch = rawUrl.charAt(end - 1);
            if (ch == '.' || ch == ',' || ch == ';' || ch == ':' || ch == '!' || ch == '?') {
                end--;
            } else {
                break;
            }
        }
        return rawUrl.substring(0, end);
    }

    private String extractDomain(String url) {
        try {
            String host = URI.create(url).getHost();
            return (host != null && !host.isBlank()) ? host : url;
        } catch (IllegalArgumentException ignored) {
            return url;
        }
    }

    /**
     * Lists non-revoked pinned messages visible to the caller ordered by {@code pinnedAt DESC}.
     */
    @Override
    public List<ChatMessageResponse> listPinnedMessages(UUID roomId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        long visibleFromSeq = resolveVisibleFromSeq(roomContext);
        List<ChatMessageDocument> pinnedMessages =
                chatMessageRepository.findVisiblePinnedMessages(roomId, visibleFromSeq, callerAccountId);
        return buildMessageResponses(roomId, pinnedMessages, visibleFromSeq, callerAccountId);
    }

    /**
     * Pins an active message in the room (max 5 pinned messages per room) and broadcasts {@code MESSAGE_PINNED}.
     */
    @Override
    public ChatMessageResponse pinMessage(UUID roomId, UUID messageId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        long visibleFromSeq = resolveVisibleFromSeq(roomContext);
        ChatMessageDocument chatMessage = messageId == null
                ? null
                : chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        if (chatMessage == null
                || (visibleFromSeq > 0 && chatMessage.getSeq() <= visibleFromSeq)
                || chatMessage.isHiddenFor(callerAccountId)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (chatMessage.isRevoked()) {
            throw new BusinessConflictException(
                    ErrorCode.MESSAGE_ALREADY_REVOKED, "Revoked messages cannot be pinned");
        }
        if (chatMessage.isSystemMessage()) {
            throw new BusinessConflictException(
                    ErrorCode.VALIDATION_FAILED, "System messages cannot be pinned");
        }
        if (chatMessage.isPinned()) {
            return toMessageResponseWithReply(chatMessage, visibleFromSeq, callerAccountId);
        }

        long currentPinnedCount = chatMessageRepository.countByRoomIdAndPinnedAtIsNotNullAndRevokedAtIsNull(roomId);
        if (currentPinnedCount >= MAX_PINNED_MESSAGES_PER_ROOM) {
            throw new BusinessConflictException(
                    ErrorCode.PIN_LIMIT_REACHED,
                    "A room can have at most " + MAX_PINNED_MESSAGES_PER_ROOM + " pinned messages");
        }

        Instant now = Instant.now();
        chatMessage.setPinnedAt(now);
        chatMessage.setPinnedBy(callerAccountId);
        ChatMessageDocument savedMessage = saveWithMetrics(chatMessage, "message_pin");
        ChatMessageResponse response =
                toMessageResponseWithReply(savedMessage, visibleFromSeq, callerAccountId);
        broadcastRoomEvent(
                ChatEventType.MESSAGE_PINNED,
                roomId,
                roomContext.room().getProjectId(),
                now,
                response);
        return response;
    }

    /**
     * Unpins a message in the room (idempotent if already unpinned) and broadcasts {@code MESSAGE_UNPINNED}.
     */
    @Override
    public ChatMessageResponse unpinMessage(UUID roomId, UUID messageId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        long visibleFromSeq = resolveVisibleFromSeq(roomContext);
        ChatMessageDocument chatMessage = messageId == null
                ? null
                : chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        if (chatMessage == null
                || (visibleFromSeq > 0 && chatMessage.getSeq() <= visibleFromSeq)
                || chatMessage.isHiddenFor(callerAccountId)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (!chatMessage.isPinned()) {
            return toMessageResponseWithReply(chatMessage, visibleFromSeq, callerAccountId);
        }

        Instant now = Instant.now();
        chatMessage.setPinnedAt(null);
        chatMessage.setPinnedBy(null);
        ChatMessageDocument savedMessage = saveWithMetrics(chatMessage, "message_unpin");
        ChatMessageResponse response =
                toMessageResponseWithReply(savedMessage, visibleFromSeq, callerAccountId);
        broadcastRoomEvent(
                ChatEventType.MESSAGE_UNPINNED,
                roomId,
                roomContext.room().getProjectId(),
                now,
                response);
        return response;
    }

    /**
     * Edits the content of an active message sent by the caller without changing room {@code updatedAt}.
     */
    @Override
    public ChatMessageResponse updateMessage(
            UUID roomId, UUID messageId, UUID callerAccountId, UpdateChatMessageRequest request) {
        if (request == null) {
            throw new FieldValidationException("content", "Message content is required");
        }
        ChatMessageDocument message = messageId == null
                ? null
                : chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        AuthorizedRoomContext ctx = chatAccessPolicy.requireCanEditMessage(roomId, message, callerAccountId);
        if (message.isHiddenFor(callerAccountId)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (message.isSystemMessage()) {
            throw new BusinessConflictException(ErrorCode.VALIDATION_FAILED, "System messages cannot be edited");
        }
        if (message.getGif() != null) {
            throw new BusinessConflictException(ErrorCode.VALIDATION_FAILED, "GIF messages cannot be edited");
        }

        boolean hasAttachedMedia = (message.getAttachmentIds() != null && !message.getAttachmentIds().isEmpty())
                || message.getSharedPostId() != null;
        String normalizedContent = hasAttachedMedia
                ? chatMessageValidator.validateAndNormalizeOptionalContent(request.content())
                : chatMessageValidator.validateAndNormalizeContent(request.content());

        boolean previousMentionAll = message.isMentionAll();
        List<UUID> previousMentionedIds = message.getMentionedAccountIds() != null
                ? message.getMentionedAccountIds()
                : List.of();
        boolean mentionFieldsProvided = request.mentionedAccountIds() != null || request.mentionAll() != null;

        Map<UUID, ChatRoomMemberDocument> activeMembersByAccountId = Map.of();
        Set<UUID> previousRecipientIds = Set.of();
        if (mentionFieldsProvided) {
            boolean requestedMentionAll = request.mentionAll() != null
                    ? Boolean.TRUE.equals(request.mentionAll())
                    : previousMentionAll;
            List<UUID> requestedMentionedIds = request.mentionedAccountIds() != null
                    ? request.mentionedAccountIds()
                    : previousMentionedIds;
            boolean needsActiveMembers = ctx.room().getRoomType() == ChatRoomType.GROUP
                    && (requestedMentionAll
                            || previousMentionAll
                            || (requestedMentionedIds != null && !requestedMentionedIds.isEmpty())
                            || !previousMentionedIds.isEmpty());
            if (needsActiveMembers) {
                activeMembersByAccountId = loadActiveMembersByAccountId(roomId);
                previousRecipientIds = resolveMentionTargetIds(
                        previousMentionAll, previousMentionedIds, activeMembersByAccountId, callerAccountId);
            }
            List<UUID> normalizedMentionedIds = chatMessageValidator.validateAndNormalizeMentions(
                    ctx.room().getRoomType(),
                    callerAccountId,
                    requestedMentionedIds,
                    requestedMentionAll,
                    activeMembersByAccountId.keySet());
            message.setMentionedAccountIds(normalizedMentionedIds);
            message.setMentionAll(requestedMentionAll);
        }

        Instant now = Instant.now();
        message.setContent(normalizedContent);
        message.setEditedAt(now);

        ChatOutboxService enabledOutboxService = resolveEnabledOutboxService();
        ChatMessageDocument saved = executeWithOutbox(enabledOutboxService, () -> {
            ChatMessageDocument updatedMessage = saveWithMetrics(message, "message_update");
            chatLastActivityService.updateLastActivityIfMatchesSource(
                    roomId,
                    updatedMessage.getId(),
                    "MESSAGE",
                    null,
                    normalizedContent,
                    updatedMessage.getSharedPostId() != null);
            enqueueIfOutboxEnabled(
                    enabledOutboxService,
                    ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED,
                    ChatMessageOutboxEventFactory.buildMessageEditedEnvelope(ctx.room(), updatedMessage));
            return updatedMessage;
        });
        ChatMessageResponse response =
                toMessageResponseWithReply(saved, ctx.member().getVisibleFromSeq(), callerAccountId);
        broadcastRoomEvent(ChatEventType.MESSAGE_UPDATED, roomId, ctx.room().getProjectId(), now, response);
        if (mentionFieldsProvided) {
            publishMentionNotification(
                    ctx.room(),
                    saved,
                    callerAccountId,
                    activeMembersByAccountId,
                    previousRecipientIds,
                    saved.getEditedAt());
        }
        return response;
    }

    /**
     * Soft-revokes a message for all participants while preserving the document and {@code seq}
     * so cursor pagination remains contiguous.
     */
    @Override
    public ChatMessageResponse revokeMessage(UUID roomId, UUID messageId, UUID callerAccountId) {
        ChatMessageDocument message = messageId == null
                ? null
                : chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        AuthorizedRoomContext ctx = chatAccessPolicy.requireCanRevokeMessage(roomId, message, callerAccountId);
        if (message.isHiddenFor(callerAccountId)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (message.isSystemMessage()) {
            throw new BusinessConflictException(ErrorCode.VALIDATION_FAILED, "System messages cannot be revoked");
        }

        Instant now = Instant.now();
        boolean wasPinned = message.isPinned();
        if (wasPinned) {
            message.setPinnedAt(null);
            message.setPinnedBy(null);
        }
        message.setRevokedAt(now);
        message.setRevokedBy(callerAccountId);

        ChatOutboxService enabledOutboxService = resolveEnabledOutboxService();
        ChatMessageDocument saved = executeWithOutbox(enabledOutboxService, () -> {
            ChatMessageDocument revokedMessage = saveWithMetrics(message, "message_revoke");
            ChatAttachmentService attachmentService = resolveChatAttachmentService();
            if (attachmentService != null) {
                attachmentService.markDeletedByTarget(ChatAttachmentTargetType.MESSAGE, revokedMessage.getId());
            }
            chatLastActivityService.updateLastActivityIfMatchesSource(
                    roomId, revokedMessage.getId(), "REVOKED", null, null, false);
            enqueueIfOutboxEnabled(
                    enabledOutboxService,
                    ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED,
                    ChatMessageOutboxEventFactory.buildMessageRevokedEnvelope(
                            ctx.room(), revokedMessage, callerAccountId, wasPinned));
            return revokedMessage;
        });

        ChatMessageResponse response =
                toMessageResponseWithReply(saved, ctx.member().getVisibleFromSeq(), callerAccountId);
        broadcastRoomEvent(ChatEventType.MESSAGE_REVOKED, roomId, ctx.room().getProjectId(), now, response);
        if (wasPinned) {
            broadcastRoomEvent(ChatEventType.MESSAGE_UNPINNED, roomId, ctx.room().getProjectId(), now, response);
        }
        return response;
    }

    private ChatOutboxService resolveEnabledOutboxService() {
        ChatOutboxService outboxService =
                chatOutboxServiceProvider != null ? chatOutboxServiceProvider.getIfAvailable() : null;
        return outboxService != null && outboxService.isEnabled() ? outboxService : null;
    }

    private <T> T executeWithOutbox(ChatOutboxService enabledOutboxService, Supplier<T> writeOperation) {
        if (enabledOutboxService == null) {
            return writeOperation.get();
        }
        return enabledOutboxService.executeAtomically(writeOperation);
    }

    private void enqueueIfOutboxEnabled(
            ChatOutboxService enabledOutboxService,
            String routingKey,
            EventEnvelope<Map<String, Object>> eventEnvelope) {
        if (enabledOutboxService == null) {
            return;
        }
        enabledOutboxService.enqueue(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE, routingKey, eventEnvelope, null);
    }

    private record PersistedSendOutcome(
            ChatMessageDocument savedMessage, List<ChatAttachmentSummaryResponse> attachedFiles) {
    }

    /**
     * Hides a non-system message strictly for {@code callerAccountId} without modifying shared room state,
     * and notifies the caller's other active sessions via personal WebSocket queue.
     */
    @Override
    public ChatHideMessageResponse hideMessageForMe(UUID roomId, UUID messageId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        long visibleFromSeq = resolveVisibleFromSeq(roomContext);
        ChatMessageDocument chatMessage = messageId == null
                ? null
                : chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        if (chatMessage == null || (visibleFromSeq > 0 && chatMessage.getSeq() <= visibleFromSeq)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (chatMessage.isSystemMessage()) {
            throw new BusinessConflictException(
                    ErrorCode.VALIDATION_FAILED, "System messages cannot be hidden");
        }

        chatRoomSequenceRepository.hideMessageForAccount(roomId, messageId, callerAccountId);
        Instant hiddenAt = Instant.now();
        ChatHideMessageResponse hideResponse = new ChatHideMessageResponse(roomId, messageId, hiddenAt);
        publishUserHiddenEvent(callerAccountId, roomId, roomContext.room().getProjectId(), hiddenAt, hideResponse);
        return hideResponse;
    }

    private void publishUserHiddenEvent(
            UUID callerAccountId,
            UUID roomId,
            UUID projectId,
            Instant timestamp,
            ChatHideMessageResponse hideResponse) {
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        try {
            publisher.publishToUser(
                    callerAccountId,
                    new ChatEventPayload(
                            ChatEventType.MESSAGE_HIDDEN_FOR_ME,
                            roomId,
                            projectId,
                            timestamp,
                            hideResponse));
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to push MESSAGE_HIDDEN_FOR_ME for roomId={}, messageId={}, callerAccountId={}",
                    roomId,
                    hideResponse.messageId(),
                    callerAccountId,
                    ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.MESSAGE_HIDDEN_FOR_ME.name());
        }
    }

    @Override
    public ChatMessageResponse recordSystemEvent(
            UUID roomId,
            UUID projectId,
            UUID actorAccountId,
            ChatSystemEventType eventType,
            UUID targetAccountId,
            Instant now) {
        if (roomId == null || actorAccountId == null || eventType == null) {
            return null;
        }
        Instant timestamp = now != null ? now : Instant.now();
        long seq = chatRoomSequenceRepository.nextSequence(roomId);

        ChatMessageDocument document = new ChatMessageDocument();
        document.setId(UUID.randomUUID());
        document.setRoomId(roomId);
        document.setProjectId(projectId);
        document.setSenderAccountId(actorAccountId);
        document.setSeq(seq);
        document.setClientMessageId(UUID.randomUUID());
        document.setContent(eventType.name());
        document.setSystemEventType(eventType);
        document.setSystemTargetAccountId(targetAccountId);
        document.setCreatedAt(timestamp);

        ChatMessageDocument saved = saveWithMetrics(document, "system_message_create");
        chatRoomSequenceRepository.advanceRoomLastSeq(roomId, seq, timestamp);
        chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, actorAccountId, seq);
        if (targetAccountId != null
                && !targetAccountId.equals(actorAccountId)
                && (eventType == ChatSystemEventType.MEMBER_ADDED
                        || eventType == ChatSystemEventType.MEMBER_JOINED_BY_LINK
                        || eventType == ChatSystemEventType.MEMBER_APPROVED)) {
            chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, targetAccountId, seq);
        }

        Set<UUID> accountIds = new HashSet<>();
        accountIds.add(actorAccountId);
        if (targetAccountId != null) {
            accountIds.add(targetAccountId);
        }
        Map<UUID, AccountSummary> summaries = accountQueryService.findAccountSummariesByIds(accountIds);
        ChatMessageResponse response = toMessageResponse(
                saved,
                summaries.get(actorAccountId),
                targetAccountId != null ? summaries.get(targetAccountId) : null,
                null,
                Map.of(),
                null,
                null,
                List.of());
        broadcastRoomEvent(ChatEventType.MESSAGE_CREATED, roomId, projectId, timestamp, response);
        return response;
    }

    private ChatMessageDocument saveWithMetrics(ChatMessageDocument document, String operation) {
        try {
            return chatMessageRepository.save(document);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError(operation);
            throw ex;
        }
    }

    private SendMessageResult resolveDuplicateMessage(ChatMessageDocument existing, UUID callerAccountId) {
        if (!callerAccountId.equals(existing.getSenderAccountId())) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT,
                    "clientMessageId already belongs to another message in this room");
        }
        return new SendMessageResult(toMessageResponseWithReply(existing, null, callerAccountId), false);
    }

    private void broadcastRoomEvent(
            ChatEventType eventType,
            UUID roomId,
            UUID projectId,
            Instant timestamp,
            ChatMessageResponse response) {
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        try {
            publisher.publishToRoom(
                    roomId,
                    projectId,
                    new ChatEventPayload(eventType, roomId, projectId, timestamp, response));
        } catch (RuntimeException ex) {
            log.warn("Failed to broadcast {} for roomId={}, messageId={}",
                    eventType, roomId, response.messageId(), ex);
            chatMetrics.incrementWsBroadcastError(eventType.name());
        }
    }

    private void notifyDmPeerOnNewMessage(
            ChatRoomDocument room, UUID senderAccountId, Instant timestamp, ChatMessageResponse response) {
        if (room == null || room.getRoomType() != ChatRoomType.DM) {
            return;
        }
        Optional<UUID> peerAccountIdOpt = room.parsedDirectKey().flatMap(key -> key.peerOf(senderAccountId));
        if (peerAccountIdOpt.isEmpty()) {
            return;
        }
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        UUID peerAccountId = peerAccountIdOpt.get();
        try {
            publisher.publishToUser(
                    peerAccountId,
                    new ChatEventPayload(
                            ChatEventType.MESSAGE_CREATED, room.getId(), null, timestamp, response));
        } catch (RuntimeException ex) {
            log.warn("Failed to push DM notification for roomId={}, peerAccountId={}",
                    room.getId(), peerAccountId, ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.MESSAGE_CREATED.name());
        }
    }

    private void notifyGroupMembersOnNewMessage(
            ChatRoomDocument room, UUID senderAccountId, Instant timestamp, ChatMessageResponse response) {
        if (room == null || room.getRoomType() != ChatRoomType.GROUP) {
            return;
        }
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        ChatRoomMemberRepository memberRepo = chatRoomMemberRepositoryProvider != null
                ? chatRoomMemberRepositoryProvider.getIfAvailable()
                : null;
        if (publisher == null || memberRepo == null) {
            return;
        }
        List<ChatRoomMemberDocument> activeMembers =
                memberRepo.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        ChatEventPayload payload = new ChatEventPayload(
                ChatEventType.MESSAGE_CREATED, room.getId(), room.getProjectId(), timestamp, response);
        for (ChatRoomMemberDocument member : activeMembers) {
            UUID memberId = member.getAccountId();
            if (memberId == null || memberId.equals(senderAccountId)) {
                continue;
            }
            try {
                publisher.publishToUser(memberId, payload);
            } catch (RuntimeException ex) {
                log.warn("Failed to push group notification for roomId={}, recipientAccountId={}",
                        room.getId(), memberId, ex);
                chatMetrics.incrementWsBroadcastError(ChatEventType.MESSAGE_CREATED.name());
            }
        }
    }

    private Map<UUID, ChatRoomMemberDocument> loadActiveMembersByAccountId(UUID roomId) {
        ChatRoomMemberRepository memberRepository = chatRoomMemberRepositoryProvider != null
                ? chatRoomMemberRepositoryProvider.getIfAvailable()
                : null;
        if (memberRepository == null) {
            return Map.of();
        }
        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE);
        Map<UUID, ChatRoomMemberDocument> membersByAccountId = new HashMap<>(activeMembers.size());
        for (ChatRoomMemberDocument member : activeMembers) {
            if (member.getAccountId() != null) {
                membersByAccountId.putIfAbsent(member.getAccountId(), member);
            }
        }
        return membersByAccountId;
    }

    private Set<UUID> resolveMentionTargetIds(
            boolean mentionAll,
            List<UUID> mentionedAccountIds,
            Map<UUID, ChatRoomMemberDocument> activeMembersByAccountId,
            UUID callerAccountId) {
        if (activeMembersByAccountId.isEmpty()) {
            return Set.of();
        }
        Set<UUID> targetIds = new LinkedHashSet<>();
        if (mentionAll) {
            for (UUID accountId : activeMembersByAccountId.keySet()) {
                if (!accountId.equals(callerAccountId)) {
                    targetIds.add(accountId);
                }
            }
            return targetIds;
        }
        if (mentionedAccountIds != null) {
            for (UUID accountId : mentionedAccountIds) {
                if (accountId != null
                        && !accountId.equals(callerAccountId)
                        && activeMembersByAccountId.containsKey(accountId)) {
                    targetIds.add(accountId);
                }
            }
        }
        return targetIds;
    }

    private void publishMentionNotification(
            ChatRoomDocument room,
            ChatMessageDocument savedMessage,
            UUID callerAccountId,
            Map<UUID, ChatRoomMemberDocument> activeMembersByAccountId,
            Set<UUID> alreadyNotifiedAccountIds,
            Instant occurredAt) {
        if (room == null
                || room.getRoomType() != ChatRoomType.GROUP
                || savedMessage == null
                || savedMessage.isRevoked()) {
            return;
        }
        boolean hasMentionAll = savedMessage.isMentionAll();
        List<UUID> mentionedIds = savedMessage.getMentionedAccountIds();
        if (!hasMentionAll && (mentionedIds == null || mentionedIds.isEmpty())) {
            return;
        }
        ApplicationEventPublisher eventPublisher = applicationEventPublisherProvider != null
                ? applicationEventPublisherProvider.getIfAvailable()
                : null;
        if (eventPublisher == null) {
            return;
        }

        Set<UUID> targetIds = resolveMentionTargetIds(
                hasMentionAll, mentionedIds, activeMembersByAccountId, callerAccountId);
        Set<UUID> unmutedRecipients = new LinkedHashSet<>();
        for (UUID targetAccountId : targetIds) {
            if (alreadyNotifiedAccountIds != null && alreadyNotifiedAccountIds.contains(targetAccountId)) {
                continue;
            }
            ChatRoomMemberDocument targetMember = activeMembersByAccountId.get(targetAccountId);
            if (targetMember != null && !targetMember.isMuted()) {
                unmutedRecipients.add(targetAccountId);
            }
        }
        if (unmutedRecipients.isEmpty()) {
            return;
        }

        String previewText = buildNotificationPreviewText(savedMessage);
        try {
            eventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                    NOTIFICATION_EVENT_MENTION,
                    room.getProjectId(),
                    callerAccountId,
                    NOTIFICATION_TARGET_MESSAGE,
                    savedMessage.getId(),
                    room.getId(),
                    room.getRoomType().name(),
                    room.getName(),
                    previewText,
                    Set.copyOf(unmutedRecipients),
                    occurredAt != null ? occurredAt : Instant.now()));
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to publish CHAT_MENTION notification event for roomId={}, messageId={}",
                    room.getId(),
                    savedMessage.getId(),
                    ex);
        }
    }

    private String buildNotificationPreviewText(ChatMessageDocument chatMessage) {
        String content = chatMessage.getContent();
        if (content != null && !content.isBlank()) {
            return truncateCodePoints(content.trim(), MAX_REPLY_PREVIEW_CODE_POINTS);
        }
        if (chatMessage.getAttachmentIds() != null && !chatMessage.getAttachmentIds().isEmpty()) {
            return "[Tệp đính kèm]";
        }
        if (chatMessage.getSharedPostId() != null) {
            return "[Bài viết được chia sẻ]";
        }
        if (chatMessage.getGif() != null) {
            return "[GIF]";
        }
        return null;
    }

    private ChatMessageDocument loadValidReplyTarget(
            UUID roomId, UUID replyToMessageId, Long visibleFromSeq, UUID callerAccountId) {
        ChatMessageDocument target = chatMessageRepository
                .findByIdAndRoomId(replyToMessageId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException("Reply target message was not found"));
        if ((visibleFromSeq != null && target.getSeq() <= visibleFromSeq)
                || target.isHiddenFor(callerAccountId)) {
            throw new ResourceNotFoundException("Reply target message was not found");
        }
        if (target.isRevoked()) {
            throw new BusinessConflictException(
                    ErrorCode.MESSAGE_ALREADY_REVOKED, "Cannot reply to a revoked message");
        }
        if (target.isSystemMessage()) {
            throw new BusinessConflictException(
                    ErrorCode.VALIDATION_FAILED, "Cannot reply to a system message");
        }
        return target;
    }

    private ChatMessageResponse toMessageResponseWithReply(
            ChatMessageDocument doc, Long visibleFromSeq, UUID callerAccountId) {
        ChatMessageDocument replyTarget = null;
        if (doc.getReplyToMessageId() != null) {
            replyTarget = chatMessageRepository
                    .findByIdAndRoomId(doc.getReplyToMessageId(), doc.getRoomId())
                    .filter(target -> visibleFromSeq == null || target.getSeq() > visibleFromSeq)
                    .orElse(null);
        }
        Set<UUID> accountIds = new HashSet<>();
        if (doc.getSenderAccountId() != null) {
            accountIds.add(doc.getSenderAccountId());
        }
        if (doc.getSystemTargetAccountId() != null) {
            accountIds.add(doc.getSystemTargetAccountId());
        }
        if (replyTarget != null && replyTarget.getSenderAccountId() != null) {
            accountIds.add(replyTarget.getSenderAccountId());
        }
        Map<UUID, AccountSummary> summaries = accountIds.isEmpty()
                ? Map.of()
                : accountQueryService.findAccountSummariesByIds(accountIds);
        ChatMessageReplyPreviewResponse replyPreview =
                replyTarget != null
                        ? toReplyPreview(replyTarget, summaries.get(replyTarget.getSenderAccountId()), callerAccountId)
                        : null;
        List<ChatMessageReactionDocument> reactions = doc.isRevoked()
                ? List.of()
                : chatMessageReactionRepository.findByRoomIdAndMessageId(doc.getRoomId(), doc.getId());
        Map<String, Long> reactionCounts = ChatMessageReactionService.aggregateCounts(reactions);
        String myReaction = ChatMessageReactionService.resolveMyReaction(reactions, callerAccountId);
        ChatSharedPostPreviewResponse sharedPostPreview =
                (!doc.isRevoked() && doc.getSharedPostId() != null)
                        ? resolveSharedPostPreviews(List.of(doc), callerAccountId).get(doc.getSharedPostId())
                        : null;
        List<ChatAttachmentSummaryResponse> messageAttachments = doc.isRevoked()
                ? List.of()
                : resolveAttachmentSummaries(List.of(doc.getId())).getOrDefault(doc.getId(), List.of());
        return toMessageResponse(
                doc,
                summaries.get(doc.getSenderAccountId()),
                doc.getSystemTargetAccountId() != null ? summaries.get(doc.getSystemTargetAccountId()) : null,
                replyPreview,
                reactionCounts,
                myReaction,
                sharedPostPreview,
                messageAttachments);
    }

    private ChatAttachmentService resolveChatAttachmentService() {
        return chatAttachmentServiceProvider != null ? chatAttachmentServiceProvider.getIfAvailable() : null;
    }

    private Map<UUID, List<ChatAttachmentSummaryResponse>> resolveAttachmentSummaries(
            Collection<UUID> activeMessageIds) {
        if (activeMessageIds == null || activeMessageIds.isEmpty()) {
            return Map.of();
        }
        ChatAttachmentService attachmentService = resolveChatAttachmentService();
        if (attachmentService == null) {
            return Map.of();
        }
        return attachmentService.findSummariesByTargets(ChatAttachmentTargetType.MESSAGE, activeMessageIds);
    }

    private Map<UUID, ChatSharedPostPreviewResponse> resolveSharedPostPreviews(
            Collection<ChatMessageDocument> docs, UUID callerAccountId) {
        if (postPreviewQueryProvider == null || docs.isEmpty()) {
            return Map.of();
        }
        Set<UUID> postIds = docs.stream()
                .filter(doc -> !doc.isRevoked())
                .map(ChatMessageDocument::getSharedPostId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (postIds.isEmpty()) {
            return Map.of();
        }
        ChatChannelPostPreviewQuery previewQuery = postPreviewQueryProvider.getIfAvailable();
        return previewQuery != null ? previewQuery.resolvePreviews(postIds, callerAccountId) : Map.of();
    }

    private ChatMessageReplyPreviewResponse toReplyPreview(
            ChatMessageDocument target, AccountSummary sender, UUID callerAccountId) {
        boolean hiddenForMe = target.isHiddenFor(callerAccountId);
        boolean revoked = target.isRevoked();
        String preview = (revoked || hiddenForMe)
                ? null
                : truncateCodePoints(target.getContent(), MAX_REPLY_PREVIEW_CODE_POINTS);
        if (!revoked && !hiddenForMe && preview == null && target.getSharedPostId() != null) {
            preview = "[Bài viết được chia sẻ]";
        } else if (!revoked
                && !hiddenForMe
                && preview == null
                && target.getAttachmentIds() != null
                && !target.getAttachmentIds().isEmpty()) {
            preview = "[Tệp đính kèm]";
        } else if (!revoked && !hiddenForMe && preview == null && target.getGif() != null) {
            preview = "[GIF]";
        }
        return new ChatMessageReplyPreviewResponse(
                target.getId(),
                target.getSeq(),
                target.getSenderAccountId(),
                sender != null ? sender.displayName() : null,
                preview,
                revoked,
                hiddenForMe);
    }

    private static String truncateCodePoints(String raw, int maxCodePoints) {
        if (raw == null) {
            return null;
        }
        int total = raw.codePointCount(0, raw.length());
        if (total <= maxCodePoints) {
            return raw;
        }
        int endOffset = raw.offsetByCodePoints(0, maxCodePoints);
        return raw.substring(0, endOffset) + "…";
    }

    private ChatMessageResponse toMessageResponse(
            ChatMessageDocument doc, AccountSummary sender, ChatMessageReplyPreviewResponse replyTo) {
        return toMessageResponse(doc, sender, null, replyTo, Map.of(), null, null, List.of());
    }

    private ChatMessageResponse toMessageResponse(
            ChatMessageDocument doc,
            AccountSummary sender,
            AccountSummary systemTarget,
            ChatMessageReplyPreviewResponse replyTo,
            Map<String, Long> reactionCounts,
            String myReaction,
            ChatSharedPostPreviewResponse sharedPost,
            List<ChatAttachmentSummaryResponse> attachments) {
        boolean revoked = doc.isRevoked();
        List<ChatAttachmentSummaryResponse> safeAttachments =
                (!revoked && attachments != null) ? attachments : List.of();
        List<UUID> safeMentionedAccountIds =
                (!revoked && doc.getMentionedAccountIds() != null) ? doc.getMentionedAccountIds() : List.of();
        ChatMessageGifResponse gifResponse =
                (!revoked && doc.getGif() != null) ? toGifResponse(doc.getGif()) : null;
        return new ChatMessageResponse(
                doc.getId(),
                doc.getRoomId(),
                doc.getProjectId(),
                doc.getSenderAccountId(),
                sender != null ? sender.displayName() : null,
                sender != null ? sender.avatarUrl() : null,
                doc.getSeq(),
                doc.getClientMessageId(),
                revoked ? null : doc.getContent(),
                revoked ? null : doc.getSharedPostId(),
                revoked ? null : sharedPost,
                revoked,
                doc.getEditedAt(),
                doc.getRevokedAt(),
                doc.getRevokedBy(),
                doc.getCreatedAt(),
                replyTo,
                revoked ? Map.of() : reactionCounts,
                revoked ? null : myReaction,
                doc.getSystemEventType(),
                doc.getSystemTargetAccountId(),
                systemTarget != null ? systemTarget.displayName() : null,
                safeAttachments,
                safeMentionedAccountIds,
                !revoked && doc.isMentionAll(),
                revoked ? null : doc.getPinnedAt(),
                revoked ? null : doc.getPinnedBy(),
                gifResponse);
    }

    private ChatMessageGifResponse toGifResponse(ChatMessageGif gif) {
        if (gif == null) {
            return null;
        }
        return new ChatMessageGifResponse(
                gif.getProvider(),
                gif.getGifId(),
                gif.getTitle(),
                gif.getUrl(),
                gif.getPreviewUrl(),
                gif.getWidth(),
                gif.getHeight());
    }

    private ChatMessageGif validateAndNormalizeGif(SendChatMessageGifRequest gifRequest) {
        String gifId = gifRequest.gifId() != null ? gifRequest.gifId().trim() : "";
        if (gifId.isEmpty() || gifId.length() > MAX_GIF_ID_LENGTH) {
            throw new FieldValidationException(
                    "gif.gifId", "gifId is required and must be at most " + MAX_GIF_ID_LENGTH + " characters");
        }
        String validatedUrl = validateGiphyHttpsUrl(gifRequest.url(), "gif.url");
        String rawPreviewUrl = gifRequest.previewUrl();
        String validatedPreviewUrl = (rawPreviewUrl == null || rawPreviewUrl.isBlank())
                ? validatedUrl
                : validateGiphyHttpsUrl(rawPreviewUrl, "gif.previewUrl");

        Integer width = gifRequest.width();
        if (width == null || width < 1 || width > MAX_GIF_DIMENSION_PX) {
            throw new FieldValidationException(
                    "gif.width", "width must be between 1 and " + MAX_GIF_DIMENSION_PX);
        }
        Integer height = gifRequest.height();
        if (height == null || height < 1 || height > MAX_GIF_DIMENSION_PX) {
            throw new FieldValidationException(
                    "gif.height", "height must be between 1 and " + MAX_GIF_DIMENSION_PX);
        }

        String normalizedTitle = normalizeGifTitle(gifRequest.title());
        return new ChatMessageGif(
                GIF_PROVIDER_GIPHY,
                gifId,
                normalizedTitle,
                validatedUrl,
                validatedPreviewUrl,
                width,
                height);
    }

    private String validateGiphyHttpsUrl(String rawUrl, String fieldName) {
        String trimmedUrl = rawUrl != null ? rawUrl.trim() : "";
        if (trimmedUrl.isEmpty()) {
            throw new FieldValidationException(fieldName, fieldName + " is required");
        }
        URI parsedUri;
        try {
            parsedUri = URI.create(trimmedUrl);
        } catch (IllegalArgumentException ex) {
            throw new FieldValidationException(fieldName, fieldName + " must be a valid GIPHY HTTPS URL");
        }
        String scheme = parsedUri.getScheme();
        String host = parsedUri.getHost();
        if (scheme == null
                || !"https".equalsIgnoreCase(scheme)
                || parsedUri.getRawUserInfo() != null
                || host == null) {
            throw new FieldValidationException(fieldName, fieldName + " must be a valid GIPHY HTTPS URL");
        }
        String lowerHost = host.toLowerCase(java.util.Locale.ROOT);
        if (!"giphy.com".equals(lowerHost) && !lowerHost.endsWith(".giphy.com")) {
            throw new FieldValidationException(fieldName, fieldName + " must point to giphy.com");
        }
        return trimmedUrl;
    }

    private String normalizeGifTitle(String rawTitle) {
        if (rawTitle == null) {
            return null;
        }
        String trimmed = rawTitle.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= MAX_GIF_TITLE_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_GIF_TITLE_LENGTH);
    }
}
