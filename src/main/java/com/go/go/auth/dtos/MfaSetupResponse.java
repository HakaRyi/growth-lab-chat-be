package com.go.go.auth.dtos;

public record MfaSetupResponse(String secret, String otpauthUri) {}
