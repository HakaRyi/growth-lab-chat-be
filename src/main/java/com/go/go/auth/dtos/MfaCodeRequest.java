package com.go.go.auth.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MfaCodeRequest {
  @NotBlank
  @Pattern(regexp = "\\d{6}", message = "MFA code must contain 6 digits")
  private String code;
}
