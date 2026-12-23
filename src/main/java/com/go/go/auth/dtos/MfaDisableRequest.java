package com.go.go.auth.dtos;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MfaDisableRequest {
  @NotBlank private String currentPassword;
}
