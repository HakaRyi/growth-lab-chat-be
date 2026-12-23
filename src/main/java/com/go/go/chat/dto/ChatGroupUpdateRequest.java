package com.go.go.chat.dto;

import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ChatGroupUpdateRequest(
        @Size(min = 1, max = 120) String name,
        @Size(max = 500) String description,
        Boolean requireApproval,
        UUID avatarAttachmentId,
        Boolean removeAvatar) {

    public ChatGroupUpdateRequest(String name, String description, Boolean requireApproval) {
        this(name, description, requireApproval, null, null);
    }
}
