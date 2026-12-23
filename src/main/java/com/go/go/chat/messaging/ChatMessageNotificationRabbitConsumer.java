package com.go.go.chat.messaging;

import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.messaging.EventEnvelope;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * RabbitMQ consumer for {@code chat.message.created} and {@code chat.message.edited} events that dispatches
 * in-app {@code CHAT_MENTION} notifications asynchronously with Manual ACK, bounded retry, DLQ, and idempotency.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatMessageNotificationRabbitConsumer {

    private static final String NOTIFICATION_EVENT_MENTION = "CHAT_MENTION";
    private static final String NOTIFICATION_TARGET_MESSAGE = "CHAT_MESSAGE";
    private static final int MAX_PREVIEW_CODE_POINTS = 160;

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final ObjectProvider<ReliableRabbitConsumerSupport> reliableConsumerSupportProvider;
    private final ObjectMapper objectMapper;

    public ChatMessageNotificationRabbitConsumer(
            ChatRoomRepository chatRoomRepository,
            ChatMessageRepository chatMessageRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                chatRoomRepository,
                chatMessageRepository,
                chatRoomMemberRepository,
                applicationEventPublisher,
                null,
                new ObjectMapper());
    }

    @Autowired
    public ChatMessageNotificationRabbitConsumer(
            ChatRoomRepository chatRoomRepository,
            ChatMessageRepository chatMessageRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectProvider<ReliableRabbitConsumerSupport> reliableConsumerSupportProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(
                chatRoomRepository,
                chatMessageRepository,
                chatRoomMemberRepository,
                applicationEventPublisher,
                reliableConsumerSupportProvider,
                objectMapperProvider != null ? objectMapperProvider.getIfAvailable(ObjectMapper::new) : new ObjectMapper());
    }

    private ChatMessageNotificationRabbitConsumer(
            ChatRoomRepository chatRoomRepository,
            ChatMessageRepository chatMessageRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectProvider<ReliableRabbitConsumerSupport> reliableConsumerSupportProvider,
            ObjectMapper objectMapper) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        this.reliableConsumerSupportProvider = reliableConsumerSupportProvider;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(
            queues = ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH,
            containerFactory = "notificationRabbitListenerContainerFactory")
    public void onNotificationQueueMessage(
            EventEnvelope<Map<String, Object>> eventEnvelope,
            Message rawAmqpMessage,
            Channel amqpChannel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag)
            throws IOException {
        ReliableRabbitConsumerSupport reliableSupport =
                reliableConsumerSupportProvider != null ? reliableConsumerSupportProvider.getIfAvailable() : null;
        if (reliableSupport == null) {
            handleNotificationEnvelope(eventEnvelope);
            if (amqpChannel != null && amqpChannel.isOpen()) {
                amqpChannel.basicAck(deliveryTag, false);
            }
            return;
        }
        reliableSupport.processWithManualAck(
                ChatMessagingConventions.CONSUMER_GROUP_NOTIFICATION,
                ChatMessagingConventions.RETRY_QUEUE_NOTIFICATION_DISPATCH,
                ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                deliveryTag,
                () -> handleNotificationEnvelope(eventEnvelope));
    }

    private void handleNotificationEnvelope(EventEnvelope<Map<String, Object>> eventEnvelope) {
        if (eventEnvelope == null || eventEnvelope.payload() == null) {
            throw new AmqpRejectAndDontRequeueException("Missing EventEnvelope or notification payload");
        }
        Map<String, Object> normalizedPayload = new LinkedHashMap<>(eventEnvelope.payload());
        normalizedPayload.putIfAbsent("hasGif", Boolean.FALSE);
        normalizedPayload.putIfAbsent("mentionAll", Boolean.FALSE);
        ChatMessageCreatedEventPayload convertedPayload =
                objectMapper.convertValue(normalizedPayload, ChatMessageCreatedEventPayload.class);
        EventEnvelope<ChatMessageCreatedEventPayload> typedEnvelope = new EventEnvelope<>(
                eventEnvelope.eventId(),
                eventEnvelope.eventType(),
                eventEnvelope.aggregateId(),
                eventEnvelope.aggregateType(),
                eventEnvelope.occurredAt(),
                convertedPayload,
                eventEnvelope.version());
        onMessageCreated(typedEnvelope);
    }

    /**
     * Handles {@code chat.message.created} / {@code chat.message.edited} payloads
     * and bridges eligible GROUP mention recipients into {@link ChatNotificationRequestedEvent}.
     */
    public void onMessageCreated(EventEnvelope<ChatMessageCreatedEventPayload> eventEnvelope) {
        if (eventEnvelope == null || eventEnvelope.payload() == null) {
            log.warn("Rejecting malformed RabbitMQ notification message: missing envelope or payload");
            throw new AmqpRejectAndDontRequeueException("Missing EventEnvelope or ChatMessageCreatedEventPayload");
        }
        ChatMessageCreatedEventPayload payload = eventEnvelope.payload();
        if (payload.messageId() == null || payload.roomId() == null || payload.senderAccountId() == null) {
            log.warn(
                    "Rejecting incomplete RabbitMQ notification message eventId={}: messageId={}, roomId={}, senderAccountId={}",
                    eventEnvelope.eventId(),
                    payload.messageId(),
                    payload.roomId(),
                    payload.senderAccountId());
            throw new AmqpRejectAndDontRequeueException(
                    "Incomplete ChatMessageCreatedEventPayload for mention notification dispatch");
        }

        if (!ChatRoomType.GROUP.name().equals(payload.roomType())) {
            return;
        }
        boolean hasMentionAll = payload.mentionAll();
        List<UUID> mentionedIds = payload.mentionedAccountIds();
        if (!hasMentionAll && (mentionedIds == null || mentionedIds.isEmpty())) {
            return;
        }

        ChatRoomDocument room = chatRoomRepository.findById(payload.roomId()).orElse(null);
        if (room == null || room.getRoomType() != ChatRoomType.GROUP) {
            log.debug("Skipping RabbitMQ mention notification because GROUP room {} was not found", payload.roomId());
            return;
        }

        ChatMessageDocument savedMessage =
                chatMessageRepository.findByIdAndRoomId(payload.messageId(), payload.roomId()).orElse(null);
        if (savedMessage == null || savedMessage.isRevoked()) {
            log.debug(
                    "Skipping RabbitMQ mention notification because message {} in room {} is missing or revoked",
                    payload.messageId(),
                    payload.roomId());
            return;
        }

        Map<UUID, ChatRoomMemberDocument> activeMembersByAccountId = loadActiveMembersByAccountId(payload.roomId());
        Set<UUID> unmutedRecipients = resolveUnmutedRecipients(
                hasMentionAll, mentionedIds, activeMembersByAccountId, payload.senderAccountId());
        if (unmutedRecipients.isEmpty()) {
            return;
        }

        String previewText = buildNotificationPreviewText(savedMessage);
        Instant occurredAt = payload.createdAt() != null
                ? payload.createdAt()
                : (savedMessage.getCreatedAt() != null ? savedMessage.getCreatedAt() : Instant.now());

        applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                NOTIFICATION_EVENT_MENTION,
                room.getProjectId(),
                payload.senderAccountId(),
                NOTIFICATION_TARGET_MESSAGE,
                savedMessage.getId(),
                room.getId(),
                room.getRoomType().name(),
                room.getName(),
                previewText,
                Set.copyOf(unmutedRecipients),
                occurredAt));
    }

    private Map<UUID, ChatRoomMemberDocument> loadActiveMembersByAccountId(UUID roomId) {
        List<ChatRoomMemberDocument> activeMembers =
                chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE);
        if (activeMembers == null || activeMembers.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ChatRoomMemberDocument> membersByAccountId = new LinkedHashMap<>();
        for (ChatRoomMemberDocument member : activeMembers) {
            if (member != null && member.getAccountId() != null) {
                membersByAccountId.putIfAbsent(member.getAccountId(), member);
            }
        }
        return membersByAccountId;
    }

    private Set<UUID> resolveUnmutedRecipients(
            boolean mentionAll,
            List<UUID> mentionedAccountIds,
            Map<UUID, ChatRoomMemberDocument> activeMembersByAccountId,
            UUID senderAccountId) {
        if (activeMembersByAccountId.isEmpty()) {
            return Set.of();
        }
        Set<UUID> unmutedRecipients = new LinkedHashSet<>();
        if (mentionAll) {
            for (Map.Entry<UUID, ChatRoomMemberDocument> entry : activeMembersByAccountId.entrySet()) {
                UUID accountId = entry.getKey();
                ChatRoomMemberDocument member = entry.getValue();
                if (accountId != null && !accountId.equals(senderAccountId) && member != null && !member.isMuted()) {
                    unmutedRecipients.add(accountId);
                }
            }
            return unmutedRecipients;
        }
        if (mentionedAccountIds != null) {
            for (UUID accountId : mentionedAccountIds) {
                if (accountId == null || accountId.equals(senderAccountId)) {
                    continue;
                }
                ChatRoomMemberDocument member = activeMembersByAccountId.get(accountId);
                if (member != null && !member.isMuted()) {
                    unmutedRecipients.add(accountId);
                }
            }
        }
        return unmutedRecipients;
    }

    private String buildNotificationPreviewText(ChatMessageDocument chatMessage) {
        String content = chatMessage.getContent();
        if (content != null && !content.isBlank()) {
            return truncateCodePoints(content.trim(), MAX_PREVIEW_CODE_POINTS);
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
}
