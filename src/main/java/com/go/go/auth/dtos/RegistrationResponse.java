package com.go.go.auth.dtos;
import java.util.UUID;
public record RegistrationResponse(UUID accountId, String email, String name, boolean emailVerified, String message) {}
