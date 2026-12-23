package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;

public record ChatJoinRequestDecisionRequest(@NotNull JoinDecision decision) {

    public enum JoinDecision {
        APPROVE,
        REJECT
    }
}
