package com.go.go.chat.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ChatReadStateUpdateRequest(@NotNull @Min(0) Long lastReadSeq) {
}
