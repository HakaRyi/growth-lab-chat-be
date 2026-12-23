package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ChatRoomAddMemberRequest(@NotNull UUID accountId) {
}
