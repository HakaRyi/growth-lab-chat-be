package com.go.go.standalone;

import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.project.enums.ProjectRole;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lightweight PostgreSQL-backed project and membership read endpoints used by growth-lab-chat-fe.
 */
@RestController
@RequiredArgsConstructor
public class StandaloneProjectController {

    private final JdbcTemplate jdbcTemplate;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    public record ProjectSummary(
            UUID id,
            String projectKey,
            String name,
            String description,
            ProjectRole currentUserRole,
            boolean archived) {}

    public record MembershipItem(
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

    @GetMapping("/api/projects")
    public ApiResponse<List<ProjectSummary>> listProjects(Authentication authentication) {
        UUID accountId = authenticatedAccountResolver.requireAccountId(authentication);
        List<ProjectSummary> projects = jdbcTemplate.query(
                """
                        SELECT p.id, p.project_key, p.name, p.description, pm.role_code,
                               (p.archived_at IS NOT NULL) AS archived
                        FROM projects p
                        JOIN project_memberships pm ON pm.project_id = p.id
                        WHERE pm.account_id = ?
                          AND pm.membership_status = 'ACTIVE'
                        ORDER BY p.created_at DESC
                        """,
                (rs, rowNum) -> new ProjectSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("project_key"),
                        rs.getString("name"),
                        rs.getString("description"),
                        ProjectRole.valueOf(rs.getString("role_code")),
                        rs.getBoolean("archived")),
                accountId);
        return ApiResponse.ok(projects, "Projects loaded");
    }

    @GetMapping("/api/projects/{projectId}/members")
    public List<MembershipItem> listProjectMembers(
            @PathVariable UUID projectId, Authentication authentication) {
        return resolveMemberships(projectId, authentication);
    }

    @GetMapping("/api/projects/{projectId}/memberships")
    public ApiResponse<List<MembershipItem>> listProjectMemberships(
            @PathVariable UUID projectId, Authentication authentication) {
        return ApiResponse.ok(resolveMemberships(projectId, authentication), "Memberships loaded");
    }

    private List<MembershipItem> resolveMemberships(UUID projectId, Authentication authentication) {
        UUID accountId = authenticatedAccountResolver.requireAccountId(authentication);
        Boolean hasAccess = jdbcTemplate.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1 FROM project_memberships
                            WHERE project_id = ? AND account_id = ? AND membership_status = 'ACTIVE'
                        )
                        """,
                Boolean.class,
                projectId,
                accountId);
        if (!Boolean.TRUE.equals(hasAccess)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project was not found");
        }
        return jdbcTemplate.query(
                """
                        SELECT a.id AS account_id, a.email, a.display_name, a.avatar_url,
                               pm.role_code, pm.membership_status, pm.joined_at
                        FROM project_memberships pm
                        JOIN accounts a ON a.id = pm.account_id
                        WHERE pm.project_id = ?
                          AND pm.membership_status = 'ACTIVE'
                          AND a.is_enabled = true
                        ORDER BY a.display_name ASC, a.email ASC
                        """,
                (rs, rowNum) -> {
                    Timestamp joinedAtTimestamp = rs.getTimestamp("joined_at");
                    return new MembershipItem(
                            rs.getObject("account_id", UUID.class),
                            rs.getString("email"),
                            rs.getString("display_name"),
                            rs.getString("avatar_url"),
                            ProjectRole.valueOf(rs.getString("role_code")),
                            rs.getString("membership_status"),
                            joinedAtTimestamp != null ? joinedAtTimestamp.toInstant() : null);
                },
                projectId);
    }
}
