package com.go.go.project.contract;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Read-only query contract exposing active project membership relationships across modules. */
public interface ProjectMembershipQueryService {

    Set<UUID> findActiveProjectIdsByAccountId(UUID accountId);

    Set<UUID> findActiveMemberAccountIdsInProjects(Collection<UUID> projectIds);
}
