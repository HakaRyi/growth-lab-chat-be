package com.go.go.standalone;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.project.enums.ProjectRole;
import com.go.go.standalone.StandaloneDirectoryStore.StandaloneProject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lightweight standalone endpoints for demo sign-in, current account profile,
 * demo project listing, and project memberships needed by growth-lab-chat-fe.
 */
@RestController
@RequiredArgsConstructor
public class StandaloneAuthController {

    private final StandaloneDirectoryStore directoryStore;
    private final StandaloneJwtService jwtService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    public record DemoLoginRequest(String email, UUID accountId) {}

    public record DemoLoginResponse(String accessToken, AccountSummary account) {}

    public record DemoProjectSummary(
            UUID id,
            String projectKey,
            String name,
            String description,
            ProjectRole currentUserRole,
            boolean archived) {}

    public record DemoMembershipItem(
            UUID accountId,
            String email,
            String displayName,
            String avatarUrl,
            ProjectRole roleCode,
            String membershipStatus,
            Instant joinedAt) {}

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "growth-lab-chat-be");
    }

    @GetMapping("/api/v1/auth/demo-accounts")
    public ApiResponse<List<AccountSummary>> listDemoAccounts() {
        return ApiResponse.ok(directoryStore.listDemoAccounts(), "Demo accounts loaded");
    }

    @PostMapping("/api/v1/auth/login")
    public ApiResponse<DemoLoginResponse> login(@RequestBody DemoLoginRequest request) {
        AccountSummary matchedAccount = null;
        if (request != null && request.accountId() != null) {
            matchedAccount = directoryStore.findEnabledAccount(request.accountId()).orElse(null);
        } else if (request != null && request.email() != null && !request.email().isBlank()) {
            matchedAccount = directoryStore.findAccountByEmail(request.email()).orElse(null);
        }
        if (matchedAccount == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Demo account was not found");
        }
        String accessToken = jwtService.issueAccessToken(matchedAccount.accountId());
        return ApiResponse.ok(new DemoLoginResponse(accessToken, matchedAccount), "Signed in");
    }

    @GetMapping("/api/v1/auth/me")
    public ApiResponse<AccountSummary> currentAccount(Authentication authentication) {
        UUID accountId = authenticatedAccountResolver.requireAccountId(authentication);
        AccountSummary summary = directoryStore.findEnabledAccount(accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account not found"));
        return ApiResponse.ok(summary, "Current account");
    }

    @GetMapping("/api/projects")
    public ApiResponse<List<DemoProjectSummary>> listProjects(Authentication authentication) {
        UUID accountId = authenticatedAccountResolver.requireAccountId(authentication);
        List<DemoProjectSummary> projects = directoryStore.listProjectsForAccount(accountId).stream()
                .map(project -> new DemoProjectSummary(
                        project.id(),
                        project.projectKey(),
                        project.name(),
                        project.description(),
                        project.memberRoles().get(accountId),
                        project.archived()))
                .toList();
        return ApiResponse.ok(projects, "Projects loaded");
    }

    @GetMapping("/api/projects/{projectId}/members")
    public List<DemoMembershipItem> listProjectMembers(
            @PathVariable UUID projectId, Authentication authentication) {
        return resolveMemberships(projectId, authentication);
    }

    @GetMapping("/api/projects/{projectId}/memberships")
    public ApiResponse<List<DemoMembershipItem>> listProjectMemberships(
            @PathVariable UUID projectId, Authentication authentication) {
        return ApiResponse.ok(resolveMemberships(projectId, authentication), "Memberships loaded");
    }

    private List<DemoMembershipItem> resolveMemberships(UUID projectId, Authentication authentication) {
        UUID accountId = authenticatedAccountResolver.requireAccountId(authentication);
        StandaloneProject project = directoryStore.findProject(projectId)
                .filter(candidate -> candidate.memberRoles().containsKey(accountId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project was not found"));
        Map<UUID, AccountSummary> accountsById =
                directoryStore.findAccountSummariesByIds(project.memberRoles().keySet());
        return project.memberRoles().entrySet().stream()
                .map(entry -> {
                    AccountSummary summary = accountsById.get(entry.getKey());
                    return new DemoMembershipItem(
                            entry.getKey(),
                            summary != null ? summary.email() : "",
                            summary != null ? summary.displayName() : entry.getKey().toString(),
                            summary != null ? summary.avatarUrl() : null,
                            entry.getValue(),
                            "ACTIVE",
                            Instant.EPOCH);
                })
                .toList();
    }
}
