package com.go.go.chat.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record AttachmentPresignRequest(
        @NotBlank 
        String originalFilename,
        @NotBlank 
        String contentType,
        @Min(1) 
        long sizeBytes) {
}
