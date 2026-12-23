package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ChatGroupAdminTransferRequest(@NotNull UUID newAdminAccountId) {
}
