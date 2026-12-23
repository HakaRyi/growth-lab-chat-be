package com.go.go.common.authorization;

import com.go.go.project.enums.ProjectRole;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * PostgreSQL-backed ProjectAccessService scoped to the methods required by the Chat module.
 */
@Service
@RequiredArgsConstructor
public class ProjectAccessService {

    private final JdbcTemplate jdbcTemplate;

    public Optional<Boolean> findProjectArchivedForWrite(UUID projectId) {
        if (projectId == null) {
            return Optional.empty();
        }
        List<Boolean> archived = jdbcTemplate.query(
                "SELECT archived_at IS NOT NULL AS archived FROM projects WHERE id = ? FOR SHARE",
                (resultSet, rowNum) -> resultSet.getBoolean("archived"),
                projectId);
        return archived.stream().findFirst();
    }

    public Optional<ProjectAccessSnapshot> findProjectAccessSnapshot(UUID projectId, UUID accountId) {
        return queryProjectAccessSnapshot(projectId, accountId, false);
    }

    public Optional<ProjectAccessSnapshot> findProjectAccessSnapshotForWrite(UUID projectId, UUID accountId) {
        return queryProjectAccessSnapshot(projectId, accountId, true);
    }

    private Optional<ProjectAccessSnapshot> queryProjectAccessSnapshot(
            UUID projectId, UUID accountId, boolean lockRows) {
        if (projectId == null || accountId == null) {
            return Optional.empty();
        }
        String lockClause = lockRows ? "FOR SHARE OF p, pm, a" : "";
        List<ProjectAccessSnapshot> snapshots = jdbcTemplate.query(
                """
                        SELECT pm.role_code, (p.archived_at IS NOT NULL) AS project_archived
                        FROM projects p
                        JOIN project_memberships pm ON pm.project_id = p.id
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE p.id = ?
                          AND pm.account_id = ?
                          AND pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                        """ + lockClause,
                (rs, rowNum) -> new ProjectAccessSnapshot(
                        projectId,
                        accountId,
                        ProjectRole.valueOf(rs.getString("role_code")),
                        rs.getBoolean("project_archived")),
                projectId,
                accountId);
        return snapshots.stream().findFirst();
    }

    public Set<UUID> findActiveMemberAccountIds(UUID projectId, Collection<UUID> accountIds) {
        if (projectId == null || accountIds == null || accountIds.isEmpty()) {
            return Set.of();
        }
        List<UUID> distinctIds = accountIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Set.of();
        }
        String placeholders = distinctIds.stream().map(id -> "?").collect(Collectors.joining(", "));
        List<Object> params = new ArrayList<>(1 + distinctIds.size());
        params.add(projectId);
        params.addAll(distinctIds);
        List<UUID> activeIds = jdbcTemplate.query(
                """
                        SELECT pm.account_id
                        FROM project_memberships pm
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE pm.project_id = ?
                          AND pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                          AND pm.account_id IN (""" + placeholders + ")",
                (rs, rowNum) -> rs.getObject("account_id", UUID.class),
                params.toArray());
        return new HashSet<>(activeIds);
    }

    public Map<UUID, ProjectRole> findActiveMemberRoles(UUID projectId, Collection<UUID> accountIds) {
        if (projectId == null || accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> distinctIds = accountIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = distinctIds.stream().map(id -> "?").collect(Collectors.joining(", "));
        List<Object> params = new ArrayList<>(1 + distinctIds.size());
        params.add(projectId);
        params.addAll(distinctIds);
        List<Map.Entry<UUID, ProjectRole>> entries = jdbcTemplate.query(
                """
                        SELECT pm.account_id, pm.role_code
                        FROM project_memberships pm
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE pm.project_id = ?
                          AND pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                          AND pm.account_id IN (""" + placeholders + ")",
                (rs, rowNum) -> Map.entry(
                        rs.getObject("account_id", UUID.class),
                        ProjectRole.valueOf(rs.getString("role_code"))),
                params.toArray());
        Map<UUID, ProjectRole> roles = new HashMap<>(entries.size());
        for (Map.Entry<UUID, ProjectRole> entry : entries) {
            roles.put(entry.getKey(), entry.getValue());
        }
        return roles;
    }

    public List<ProjectDefaultChannelSeed> findAllProjectDefaultChannelSeeds() {
        return queryProjectDefaultChannelSeeds(null);
    }

    public Optional<ProjectDefaultChannelSeed> findProjectDefaultChannelSeed(UUID projectId) {
        if (projectId == null) {
            return Optional.empty();
        }
        return queryProjectDefaultChannelSeeds(projectId).stream().findFirst();
    }

    private List<ProjectDefaultChannelSeed> queryProjectDefaultChannelSeeds(UUID projectIdFilter) {
        StringBuilder sql = new StringBuilder("""
                SELECT p.id AS project_id,
                       p.archived_at AS archived_at,
                       pm.account_id AS account_id,
                       pm.role_code AS role_code
                FROM projects p
                JOIN project_memberships pm ON pm.project_id = p.id
                JOIN accounts a ON a.id = pm.account_id
                WHERE pm.membership_status = 'ACTIVE'
                  AND a.is_enabled = true
                """);
        List<Object> params = new ArrayList<>();
        if (projectIdFilter != null) {
            sql.append("  AND p.id = ?\n");
            params.add(projectIdFilter);
        }
        sql.append("""
                ORDER BY p.created_at ASC,
                         CASE pm.role_code
                             WHEN 'OWNER' THEN 0
                             WHEN 'ADMIN' THEN 1
                             WHEN 'MEMBER' THEN 2
                             ELSE 3
                         END,
                         pm.account_id ASC
                """);

        Map<UUID, SeedAccumulator> grouped = new LinkedHashMap<>();
        jdbcTemplate.query(
                sql.toString(),
                rs -> {
                    UUID projectId = rs.getObject("project_id", UUID.class);
                    Timestamp archivedTs = rs.getTimestamp("archived_at");
                    Instant archivedAt = archivedTs != null ? archivedTs.toInstant() : null;
                    UUID accountId = rs.getObject("account_id", UUID.class);
                    ProjectRole role = ProjectRole.valueOf(rs.getString("role_code"));
                    grouped
                            .computeIfAbsent(projectId, id -> new SeedAccumulator(id, archivedAt))
                            .members
                            .add(new ProjectActiveMember(accountId, role));
                },
                params.toArray());

        List<ProjectDefaultChannelSeed> seeds = new ArrayList<>(grouped.size());
        for (SeedAccumulator accumulator : grouped.values()) {
            seeds.add(new ProjectDefaultChannelSeed(
                    accumulator.projectId, accumulator.archivedAt, List.copyOf(accumulator.members)));
        }
        return seeds;
    }

    private static final class SeedAccumulator {
        private final UUID projectId;
        private final Instant archivedAt;
        private final List<ProjectActiveMember> members = new ArrayList<>();

        private SeedAccumulator(UUID projectId, Instant archivedAt) {
            this.projectId = projectId;
            this.archivedAt = archivedAt;
        }
    }

    public record ProjectActiveMember(UUID accountId, ProjectRole role) {}

    public record ProjectDefaultChannelSeed(
            UUID projectId, Instant archivedAt, List<ProjectActiveMember> activeMembers) {}

    public record ProjectAccessSnapshot(
            UUID projectId,
            UUID accountId,
            ProjectRole role,
            boolean projectArchived) {}
}
