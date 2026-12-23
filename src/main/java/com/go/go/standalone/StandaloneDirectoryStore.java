package com.go.go.standalone;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.common.authorization.ProjectAccessService.ProjectActiveMember;
import com.go.go.common.authorization.ProjectAccessService.ProjectDefaultChannelSeed;
import com.go.go.project.enums.ProjectRole;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * In-memory demo directory of accounts and projects so the standalone Chat backend
 * runs without PostgreSQL or core Auth/Project modules.
 */
@Component
public class StandaloneDirectoryStore {

    public static final UUID ALICE_ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    public static final UUID BOB_ACCOUNT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    public static final UUID CHARLIE_ACCOUNT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    public static final UUID DEMO_PROJECT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    public record StandaloneProject(
            UUID id,
            String projectKey,
            String name,
            String description,
            boolean archived,
            Map<UUID, ProjectRole> memberRoles) {}

    private final Map<UUID, AccountSummary> accountsById = new LinkedHashMap<>();
    private final Map<UUID, StandaloneProject> projectsById = new LinkedHashMap<>();

    public StandaloneDirectoryStore() {
        registerAccount(new AccountSummary(ALICE_ACCOUNT_ID, "Alice Nguyen", "alice@growthlab.local", null, true));
        registerAccount(new AccountSummary(BOB_ACCOUNT_ID, "Bob Tran", "bob@growthlab.local", null, true));
        registerAccount(new AccountSummary(CHARLIE_ACCOUNT_ID, "Charlie Le", "charlie@growthlab.local", null, true));

        Map<UUID, ProjectRole> defaultProjectRoles = new LinkedHashMap<>();
        defaultProjectRoles.put(ALICE_ACCOUNT_ID, ProjectRole.OWNER);
        defaultProjectRoles.put(BOB_ACCOUNT_ID, ProjectRole.ADMIN);
        defaultProjectRoles.put(CHARLIE_ACCOUNT_ID, ProjectRole.MEMBER);

        projectsById.put(
                DEMO_PROJECT_ID,
                new StandaloneProject(
                        DEMO_PROJECT_ID,
                        "CHAT",
                        "Growth Lab Chat Workspace",
                        "Standalone workspace for Chat module (DM, Group Chat, and Project Channels)",
                        false,
                        Map.copyOf(defaultProjectRoles)));
    }

    private void registerAccount(AccountSummary accountSummary) {
        accountsById.put(accountSummary.accountId(), accountSummary);
    }

    public List<AccountSummary> listDemoAccounts() {
        return List.copyOf(accountsById.values());
    }

    public Optional<AccountSummary> findAccountByEmail(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        return accountsById.values().stream()
                .filter(account -> account.email().equalsIgnoreCase(normalizedEmail))
                .findFirst();
    }

    public boolean isAccountEnabled(UUID accountId) {
        AccountSummary accountSummary = accountsById.get(accountId);
        return accountSummary != null && accountSummary.enabled();
    }

    public Optional<AccountSummary> findEnabledAccount(UUID accountId) {
        AccountSummary accountSummary = accountsById.get(accountId);
        if (accountSummary == null || !accountSummary.enabled()) {
            return Optional.empty();
        }
        return Optional.of(accountSummary);
    }

    public Map<UUID, AccountSummary> findAccountSummariesByIds(Collection<UUID> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, AccountSummary> matchedSummaries = new LinkedHashMap<>();
        for (UUID accountId : accountIds) {
            AccountSummary summary = accountsById.get(accountId);
            if (summary != null) {
                matchedSummaries.put(accountId, summary);
            }
        }
        return matchedSummaries;
    }

    public List<AccountSummary> searchEnabledAccounts(String query, UUID excludeAccountId, int limit) {
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return accountsById.values().stream()
                .filter(AccountSummary::enabled)
                .filter(account -> !account.accountId().equals(excludeAccountId))
                .filter(account -> normalizedQuery.isEmpty()
                        || account.displayName().toLowerCase(Locale.ROOT).contains(normalizedQuery)
                        || account.email().toLowerCase(Locale.ROOT).contains(normalizedQuery))
                .limit(Math.max(1, limit))
                .toList();
    }

    public List<StandaloneProject> listProjectsForAccount(UUID accountId) {
        return projectsById.values().stream()
                .filter(project -> project.memberRoles().containsKey(accountId))
                .toList();
    }

    public Optional<StandaloneProject> findProject(UUID projectId) {
        return Optional.ofNullable(projectsById.get(projectId));
    }

    public Optional<ProjectAccessSnapshot> findProjectAccessSnapshot(UUID projectId, UUID accountId) {
        StandaloneProject project = projectsById.get(projectId);
        if (project == null || !isAccountEnabled(accountId)) {
            return Optional.empty();
        }
        ProjectRole role = project.memberRoles().get(accountId);
        if (role == null) {
            return Optional.empty();
        }
        return Optional.of(new ProjectAccessSnapshot(projectId, accountId, role, project.archived()));
    }

    public Set<UUID> findActiveMemberAccountIds(UUID projectId, Collection<UUID> accountIds) {
        StandaloneProject project = projectsById.get(projectId);
        if (project == null || accountIds == null || accountIds.isEmpty()) {
            return Set.of();
        }
        return accountIds.stream()
                .filter(accountId -> project.memberRoles().containsKey(accountId) && isAccountEnabled(accountId))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Map<UUID, ProjectRole> findActiveMemberRoles(UUID projectId, Collection<UUID> accountIds) {
        StandaloneProject project = projectsById.get(projectId);
        if (project == null || accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ProjectRole> roles = new LinkedHashMap<>();
        for (UUID accountId : accountIds) {
            ProjectRole role = project.memberRoles().get(accountId);
            if (role != null && isAccountEnabled(accountId)) {
                roles.put(accountId, role);
            }
        }
        return roles;
    }

    public List<ProjectDefaultChannelSeed> findAllProjectDefaultChannelSeeds() {
        return projectsById.values().stream()
                .map(this::toDefaultChannelSeed)
                .toList();
    }

    public Optional<ProjectDefaultChannelSeed> findProjectDefaultChannelSeed(UUID projectId) {
        return Optional.ofNullable(projectsById.get(projectId)).map(this::toDefaultChannelSeed);
    }

    public Set<UUID> findActiveProjectIdsByAccountId(UUID accountId) {
        return projectsById.values().stream()
                .filter(project -> project.memberRoles().containsKey(accountId))
                .map(StandaloneProject::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Set<UUID> findActiveMemberAccountIdsInProjects(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> memberIds = new LinkedHashSet<>();
        for (UUID projectId : projectIds) {
            StandaloneProject project = projectsById.get(projectId);
            if (project != null) {
                memberIds.addAll(project.memberRoles().keySet());
            }
        }
        return memberIds;
    }

    private ProjectDefaultChannelSeed toDefaultChannelSeed(StandaloneProject project) {
        List<ProjectActiveMember> activeMembers = project.memberRoles().entrySet().stream()
                .filter(entry -> isAccountEnabled(entry.getKey()))
                .map(entry -> new ProjectActiveMember(entry.getKey(), entry.getValue()))
                .toList();
        return new ProjectDefaultChannelSeed(project.id(), null, activeMembers);
    }
}
