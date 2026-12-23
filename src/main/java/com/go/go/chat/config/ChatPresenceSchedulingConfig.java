package com.go.go.chat.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables periodic TTL sweep scheduling for Chat account Presence expiration. */
@Configuration
@EnableScheduling
public class ChatPresenceSchedulingConfig {
}
