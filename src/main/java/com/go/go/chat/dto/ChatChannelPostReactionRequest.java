package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPostReactionType;
import jakarta.validation.constraints.NotNull;

public record ChatChannelPostReactionRequest(@NotNull ChatPostReactionType reactionType) {
}
