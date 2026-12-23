package com.go.go.auth.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class ResetPasswordRequest {
    @NotBlank private String token;
    @NotBlank @Size(min = 8, max = 50) private String newPassword;
}
