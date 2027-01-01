package com.payflow.ledger;

import com.payflow.account.Account;
import com.payflow.account.AccountRepository;
import com.payflow.account.AccountService;
import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Único lugar que move dinheiro: saldos e lançamentos mudam juntos ou nada muda. */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final AccountService accountService;
    private final LedgerEntryRepository entries;
    private final EntityManager entityManager;

    public LedgerService(
            AccountRepository accounts,
            AccountService accountService,
            LedgerEntryRepository entries,
            EntityManager entityManager) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.entries = entries;
        this.entityManager = entityManager;
    }

    /**
     * Debita uma conta e credita a outra no mesmo valor. Participa da transação de quem chama, se houver.
     *
     * @return o id do movimento, comum aos dois lançamentos
     */
    @Transactional
    public UUID post(MovementType type, UUID debitAccountId, UUID creditAccountId, long amountCents) {
        if (amountCents <= 0) {
            throw new IllegalArgumentException("O valor do movimento precisa ser positivo");
        }
        if (debitAccountId.equals(creditAccountId)) {
            throw new IllegalArgumentException("O movimento precisa de duas contas diferentes");
        }

        List<Account> locked = lockAccounts(debitAccountId, creditAccountId);
        boolean debitIsFirst = locked.getFirst().getId().equals(debitAccountId);
        Account debit = debitIsFirst ? locked.getFirst() : locked.getLast();
        Account credit = debitIsFirst ? locked.getLast() : locked.getFirst();

        debit.applyEntry(-amountCents);
        credit.applyEntry(amountCents);

        // O horário é lido depois do bloqueio para o extrato seguir a ordem em que os saldos mudaram
        Instant now = Instant.now();
        UUID movementId = UUID.randomUUID();
        entries.save(new LedgerEntry(movementId, debitAccountId, type, -amountCents, now));
        entries.save(new LedgerEntry(movementId, creditAccountId, type, amountCents, now));
        return movementId;
    }

    @Transactional(readOnly = true)
    public Page<LedgerEntry> statement(UUID accountId, Pageable pageable) {
        accountService.getCustomer(accountId);
        return entries.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, pageable);
    }

    /** Bloqueia as duas contas até o fim da transação de quem chama e devolve os saldos atuais. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Account> lockAccounts(UUID first, UUID second) {
        List<Account> locked = accounts.lockAllInIdOrder(List.of(first, second));
        if (locked.size() != 2) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_FOUND, "Conta não encontrada.");
        }
        // Se a conta já estava carregada na transação, o Hibernate manteria o saldo lido antes do bloqueio
        locked.forEach(entityManager::refresh);
        return locked;
    }
}
