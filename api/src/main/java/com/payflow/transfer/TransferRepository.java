package com.payflow.transfer;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    Optional<Transfer> findByIdempotencyKey(String idempotencyKey);

    @Query("""
            select coalesce(sum(t.amountCents), 0)
            from Transfer t
            where t.payerAccountId = :payerAccountId
              and t.status = com.payflow.transfer.TransferStatus.COMPLETED
              and t.createdAt >= :since
            """)
    long sumCompletedSince(UUID payerAccountId, Instant since);
}
