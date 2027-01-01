package com.payflow.account;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Page<Account> findByTypeOrderByCreatedAtAscIdAsc(AccountType type, Pageable pageable);

    Optional<Account> findByIdAndType(UUID id, AccountType type);

    boolean existsByDocumentHash(String documentHash);

    /** A ordem fixa por id evita deadlock entre movimentos opostos (A para B e B para A). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockAllInIdOrder(Collection<UUID> ids);
}
