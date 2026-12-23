package com.go.go.auth.dtos;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class ProfileUpdateRequest {
    @Size(min = 1, max = 120) private String displayName;
    @Size(max = 2048) private String avatarUrl;
}
