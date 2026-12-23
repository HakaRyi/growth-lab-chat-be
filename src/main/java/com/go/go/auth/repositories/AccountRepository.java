package com.go.go.auth.repositories;

import com.go.go.auth.entities.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmail(String email);

    @Query("select a from Account a where a.enable = true and "
            + "(lower(a.displayName) like lower(concat('%', :query, '%')) or "
            + "lower(a.email) like lower(concat('%', :query, '%')))")
    List<Account> searchCandidates(@Param("query") String query, Pageable pageable);

    List<Account> findByEnableTrueOrderByDisplayNameAsc(Pageable pageable);
}
