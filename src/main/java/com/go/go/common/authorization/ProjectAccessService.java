package com.go.go.common.authorization;

import com.go.go.project.enums.ProjectRole;
import com.go.go.standalone.StandaloneDirectoryStore;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Standalone ProjectAccessService backed by StandaloneDirectoryStore so the Chat module
 * runs without PostgreSQL or core Project/Membership tables.
 */
@Service
@RequiredArgsConstructor
public class ProjectAccessService {

    private final StandaloneDirectoryStore directoryStore;

    public Optional<ProjectAccessSnapshot> findProjectAccessSnapshot(UUID projectId, UUID accountId) {
        return directoryStore.findProjectAccessSnapshot(projectId, accountId);
    }

    public Optional<ProjectAccessSnapshot> findProjectAccessSnapshotForWrite(UUID projectId, UUID accountId) {
        return directoryStore.findProjectAccessSnapshot(projectId, accountId);
    }

    public Set<UUID> findActiveMemberAccountIds(UUID projectId, Collection<UUID> accountIds) {
        return directoryStore.findActiveMemberAccountIds(projectId, accountIds);
    }

    public Map<UUID, ProjectRole> findActiveMemberRoles(UUID projectId, Collection<UUID> accountIds) {
        return directoryStore.findActiveMemberRoles(projectId, accountIds);
    }

    public List<ProjectDefaultChannelSeed> findAllProjectDefaultChannelSeeds() {
        return directoryStore.findAllProjectDefaultChannelSeeds();
    }

    public Optional<ProjectDefaultChannelSeed> findProjectDefaultChannelSeed(UUID projectId) {
        return directoryStore.findProjectDefaultChannelSeed(projectId);
    }

    public Optional<Boolean> findProjectArchivedForWrite(UUID projectId) {
        return directoryStore.findProject(projectId).map(StandaloneDirectoryStore.StandaloneProject::archived);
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
