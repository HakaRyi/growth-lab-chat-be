package com.go.go.auth.dtos;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class RegisterRequest {
    @NotBlank @Email private String email;
    @NotBlank @Size(max = 120) private String name;
    @NotBlank @Size(min = 8, max = 50) private String password;
    @NotBlank @Size(min = 8, max = 50) private String confirmPassword;
}
