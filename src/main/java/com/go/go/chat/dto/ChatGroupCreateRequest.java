package com.go.go.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record ChatGroupCreateRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description,
        List<@NotNull UUID> memberAccountIds,
        boolean requireApproval) {
}
