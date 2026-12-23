package com.go.go.chat.messaging;

import java.util.regex.Pattern;

/**
 * Naming conventions and shared exchange constants for Chat Module V2 RabbitMQ messaging.
 *
 * <p>Conventions:
 * <ul>
 *   <li>Shared topic exchange: {@code go.chat.events}</li>
 *   <li>Shared dead-letter exchange: {@code go.chat.dlx}</li>
 *   <li>Routing key: {@code chat.<aggregate>.<action>} (e.g. {@code chat.message.created})</li>
 *   <li>Queue: {@code go.chat.<consumer-group>.<purpose>.q}</li>
 *   <li>Dead-letter queue: {@code go.chat.<consumer-group>.<purpose>.dlq}</li>
 * </ul>
 */
public final class ChatMessagingConventions {

    public static final String CHAT_EVENTS_EXCHANGE = "go.chat.events";
    public static final String CHAT_DEAD_LETTER_EXCHANGE = "go.chat.dlx";

    public static final String ROUTING_KEY_MESSAGE_CREATED = "chat.message.created";
    public static final String ROUTING_KEY_MESSAGE_EDITED = "chat.message.edited";
    public static final String ROUTING_KEY_MESSAGE_REVOKED = "chat.message.revoked";
    public static final String ROUTING_KEY_ATTACHMENT_UPLOADED = "chat.attachment.uploaded";
    public static final String ROUTING_KEY_SEARCH_INDEX_REQUESTED = "chat.search.index-requested";

    public static final String CONSUMER_GROUP_NOTIFICATION = "notification";
    public static final String PURPOSE_DISPATCH = "dispatch";
    public static final String QUEUE_NOTIFICATION_DISPATCH = "go.chat.notification.dispatch.q";
    public static final String RETRY_QUEUE_NOTIFICATION_DISPATCH = "go.chat.notification.dispatch.retry.q";
    public static final String DLQ_NOTIFICATION_DISPATCH = "go.chat.notification.dispatch.dlq";

    public static final String CONSUMER_GROUP_ATTACHMENT = "attachment";
    public static final String PURPOSE_PROCESS = "process";
    public static final String QUEUE_ATTACHMENT_PROCESS = "go.chat.attachment.process.q";
    public static final String RETRY_QUEUE_ATTACHMENT_PROCESS = "go.chat.attachment.process.retry.q";
    public static final String DLQ_ATTACHMENT_PROCESS = "go.chat.attachment.process.dlq";

    public static final String CONSUMER_GROUP_SEARCH = "search";
    public static final String PURPOSE_INDEX = "index";
    public static final String QUEUE_SEARCH_INDEX = "go.chat.search.index.q";
    public static final String RETRY_QUEUE_SEARCH_INDEX = "go.chat.search.index.retry.q";
    public static final String DLQ_SEARCH_INDEX = "go.chat.search.index.dlq";

    private static final Pattern SEGMENT_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

    private ChatMessagingConventions() {
    }

    public static String routingKey(String aggregate, String action) {
        String normalizedAggregate = requireValidSegment(aggregate, "aggregate");
        String normalizedAction = requireValidSegment(action, "action");
        return "chat." + normalizedAggregate + "." + normalizedAction;
    }

    public static String queueName(String consumerGroup, String purpose) {
        String normalizedGroup = requireValidSegment(consumerGroup, "consumerGroup");
        String normalizedPurpose = requireValidSegment(purpose, "purpose");
        return "go.chat." + normalizedGroup + "." + normalizedPurpose + ".q";
    }

    public static String deadLetterQueueName(String consumerGroup, String purpose) {
        String normalizedGroup = requireValidSegment(consumerGroup, "consumerGroup");
        String normalizedPurpose = requireValidSegment(purpose, "purpose");
        return "go.chat." + normalizedGroup + "." + normalizedPurpose + ".dlq";
    }

    private static String requireValidSegment(String rawSegment, String segmentName) {
        if (rawSegment == null || rawSegment.isBlank()) {
            throw new IllegalArgumentException(segmentName + " must not be blank");
        }
        String trimmedSegment = rawSegment.trim();
        if (!SEGMENT_PATTERN.matcher(trimmedSegment).matches()) {
            throw new IllegalArgumentException(
                    segmentName + " must match lowercase kebab-case [a-z0-9-], got: " + trimmedSegment);
        }
        return trimmedSegment;
    }
}
