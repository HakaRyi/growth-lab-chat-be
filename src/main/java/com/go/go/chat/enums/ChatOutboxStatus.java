package com.go.go.chat.enums;

/** Lifecycle state of a transactional MongoDB Outbox event awaiting RabbitMQ publication. */
public enum ChatOutboxStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    FAILED
}
