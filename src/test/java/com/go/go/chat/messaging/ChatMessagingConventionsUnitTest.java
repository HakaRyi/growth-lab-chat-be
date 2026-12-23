package com.go.go.chat.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ChatMessagingConventionsUnitTest {

    @Test
    void buildsCanonicalExchangeRoutingKeyAndQueueNames() {
        assertThat(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE).isEqualTo("go.chat.events");
        assertThat(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE).isEqualTo("go.chat.dlx");
        assertThat(ChatMessagingConventions.routingKey("message", "created"))
                .isEqualTo("chat.message.created");
        assertThat(ChatMessagingConventions.queueName("notification", "dispatch"))
                .isEqualTo("go.chat.notification.dispatch.q");
        assertThat(ChatMessagingConventions.deadLetterQueueName("notification", "dispatch"))
                .isEqualTo("go.chat.notification.dispatch.dlq");
        assertThat(ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH)
                .isEqualTo(ChatMessagingConventions.queueName(
                        ChatMessagingConventions.CONSUMER_GROUP_NOTIFICATION,
                        ChatMessagingConventions.PURPOSE_DISPATCH));
        assertThat(ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH)
                .isEqualTo(ChatMessagingConventions.deadLetterQueueName(
                        ChatMessagingConventions.CONSUMER_GROUP_NOTIFICATION,
                        ChatMessagingConventions.PURPOSE_DISPATCH));
    }

    @Test
    void rejectsNonKebabCaseSegments() {
        assertThatThrownBy(() -> ChatMessagingConventions.routingKey("Message", "created"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChatMessagingConventions.queueName("notification", "bad_name"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
