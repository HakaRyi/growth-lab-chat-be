package com.go.go.chat.listener;

import com.go.go.chat.service.ChatChannelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Backfills Default Project Channels on startup for legacy projects created before Chat V2.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatDefaultChannelBackfillRunner {

    private final ChatChannelService chatChannelService;

    @Value("${app.chat.default-channel.backfill-on-startup:true}")
    private boolean backfillOnStartup = true;

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!backfillOnStartup) {
            return;
        }
        try {
            chatChannelService.backfillMissingDefaultProjectChannels();
        } catch (RuntimeException ex) {
            log.warn("Default project channel backfill on startup failed", ex);
        }
    }
}
