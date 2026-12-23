package com.go.go.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically triggers {@link ChatChannelPostScheduleService} to publish due scheduled Channel posts
 * ({@code US-CHAT-V2-19}).
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.chat.channel.schedule",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class ChatChannelPostScheduler {

    private final ChatChannelPostScheduleService scheduleService;

    @Scheduled(fixedDelayString = "${app.chat.channel.schedule.poll-interval-ms:15000}")
    public void pollAndPublishScheduledPosts() {
        scheduleService.processDueScheduledPosts();
    }
}
