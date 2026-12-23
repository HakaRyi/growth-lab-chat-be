package com.go.go.chat.dto;

import jakarta.validation.constraints.NotBlank;

public record PutChatMessageReactionRequest(@NotBlank String reactionType) {
}
