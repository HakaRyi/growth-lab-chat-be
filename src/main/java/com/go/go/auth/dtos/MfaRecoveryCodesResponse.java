package com.go.go.auth.dtos;

import java.util.List;

public record MfaRecoveryCodesResponse(String message, List<String> recoveryCodes) {}
