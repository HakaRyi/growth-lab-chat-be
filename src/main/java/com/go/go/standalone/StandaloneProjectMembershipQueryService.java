package com.go.go.standalone;

import com.go.go.project.contract.ProjectMembershipQueryService;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StandaloneProjectMembershipQueryService implements ProjectMembershipQueryService {

    private final StandaloneDirectoryStore directoryStore;

    @Override
    public Set<UUID> findActiveProjectIdsByAccountId(UUID accountId) {
        return directoryStore.findActiveProjectIdsByAccountId(accountId);
    }

    @Override
    public Set<UUID> findActiveMemberAccountIdsInProjects(Collection<UUID> projectIds) {
        return directoryStore.findActiveMemberAccountIdsInProjects(projectIds);
    }
}
