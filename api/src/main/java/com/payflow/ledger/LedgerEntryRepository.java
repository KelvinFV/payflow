package com.payflow.ledger;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    /**
     * A outra perna só é buscada nas transferências: a do depósito é a conta SYSTEM, que não aparece
     * na api. Cada movimento tem no máximo duas pernas, então a junção não repete lançamentos; por ser
     * left join, também não some com nenhum. Só o nome é lido da outra conta: carregar a entidade
     * decifraria o documento dela.
     */
    @Query(
            value = """
                    select new com.payflow.ledger.StatementItemResponse(
                        e.id, e.type, e.amountCents, counterparty.holderName, e.createdAt)
                    from LedgerEntry e
                    left join LedgerEntry other on e.type = com.payflow.ledger.MovementType.TRANSFER
                        and other.movementId = e.movementId and other.id <> e.id
                    left join Account counterparty on counterparty.id = other.accountId
                    where e.accountId = :accountId
                    order by e.createdAt desc, e.id desc
                    """,
            countQuery = "select count(e) from LedgerEntry e where e.accountId = :accountId")
    Page<StatementItemResponse> findStatement(UUID accountId, Pageable pageable);
}
