package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** Request payload to schedule or reschedule a Channel post ({@code US-CHAT-V2-19}). */
public record ChatChannelPostScheduleRequest(
        @NotNull Instant scheduledAt,
        String scheduleTimezone) {
}
