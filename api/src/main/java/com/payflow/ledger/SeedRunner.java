package com.payflow.ledger;

import com.payflow.account.Account;
import com.payflow.account.AccountService;
import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Contas de demonstração. Não é uma migração porque o SQL não teria como cifrar o documento. */
@Component
@ConditionalOnProperty(name = "payflow.seed.enabled", havingValue = "true", matchIfMissing = true)
public class SeedRunner implements ApplicationRunner {

    private record Seed(String holderName, String document, long depositCents) {}

    // Pessoas e CPFs fictícios, só com dígitos verificadores válidos
    private static final List<Seed> SEEDS = List.of(
            new Seed("Ana Souza", "123.456.789-09", 150_000),
            new Seed("Bruno Lima", "987.654.321-00", 80_000),
            new Seed("Carla Mendes", "111.444.777-35", 25_000));

    private final AccountService accountService;
    private final LedgerService ledgerService;
    private final TransactionTemplate transaction;

    public SeedRunner(AccountService accountService, LedgerService ledgerService, TransactionTemplate transaction) {
        this.accountService = accountService;
        this.ledgerService = ledgerService;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        SEEDS.forEach(this::createIfMissing);
    }

    private void createIfMissing(Seed seed) {
        try {
            // Conta e depósito na mesma transação: uma falha no meio não deixa conta sem saldo
            transaction.executeWithoutResult(_ -> {
                Account account = accountService.create(seed.holderName(), seed.document());
                ledgerService.post(MovementType.DEPOSIT, Account.SYSTEM_ID, account.getId(), seed.depositCents());
            });
        } catch (ApiException ex) {
            // Documento já cadastrado significa que a conta foi criada em uma subida anterior
            if (ex.code() != ErrorCode.DOCUMENT_ALREADY_REGISTERED) {
                throw ex;
            }
        }
    }
}
