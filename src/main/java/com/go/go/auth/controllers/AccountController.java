package com.go.go.auth.controllers;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.go.go.auth.dtos.ProfileResponse;
import com.go.go.auth.dtos.ProfileUpdateRequest;
import com.go.go.auth.services.AccountService;
import com.go.go.common.security.AuthenticatedAccountResolver;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
@Tag(name = "Account", description = "Current account profile")
@SecurityRequirement(name = "bearerAuth")
public class AccountController {
    private final AccountService accountService;
    private final AuthenticatedAccountResolver resolver;

    @GetMapping("/me")
    public ProfileResponse getMyProfile(Authentication authentication) {
        return accountService.getMyProfile(resolver.requireAccountId(authentication));
    }

    @PatchMapping("/me")
    public ProfileResponse updateMyProfile(Authentication authentication,
            @Valid @RequestBody ProfileUpdateRequest request) {
        return accountService.updateMyProfile(resolver.requireAccountId(authentication), request);
    }
}
