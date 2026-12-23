package com.go.go.standalone;

import com.go.go.project.contract.ProjectMembershipQueryService;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * PostgreSQL-backed ProjectMembershipQueryService for the standalone Chat backend.
 */
@Service
@RequiredArgsConstructor
public class StandaloneProjectMembershipQueryService implements ProjectMembershipQueryService {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Set<UUID> findActiveProjectIdsByAccountId(UUID accountId) {
        if (accountId == null) {
            return Set.of();
        }
        List<UUID> projectIds = jdbcTemplate.query(
                """
                        SELECT pm.project_id
                        FROM project_memberships pm
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE pm.account_id = ?
                          AND pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                        """,
                (rs, rowNum) -> rs.getObject("project_id", UUID.class),
                accountId);
        return new HashSet<>(projectIds);
    }

    @Override
    public Set<UUID> findActiveMemberAccountIdsInProjects(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            return Set.of();
        }
        List<UUID> distinctProjectIds = projectIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinctProjectIds.isEmpty()) {
            return Set.of();
        }
        String placeholders = distinctProjectIds.stream().map(id -> "?").collect(Collectors.joining(", "));
        List<UUID> accountIds = jdbcTemplate.query(
                """
                        SELECT DISTINCT pm.account_id
                        FROM project_memberships pm
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                          AND pm.project_id IN (""" + placeholders + ")",
                (rs, rowNum) -> rs.getObject("account_id", UUID.class),
                distinctProjectIds.toArray());
        return new HashSet<>(accountIds);
    }
}
