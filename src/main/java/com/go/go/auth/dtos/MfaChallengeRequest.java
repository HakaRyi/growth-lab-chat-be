package com.go.go.auth.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MfaChallengeRequest {
  @NotBlank private String challengeToken;

  @NotBlank
  @Pattern(regexp = "(?:\\d{6}|[A-Za-z0-9]{5}-?[A-Za-z0-9]{5})")
  private String code;
}
