package com.payflow.transfer;

import com.payflow.account.Account;
import com.payflow.account.AccountService;
import com.payflow.ledger.LedgerService;
import com.payflow.ledger.MovementType;
import com.payflow.outbox.Outbox;
import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TransferService {

    private static final ZoneId DAILY_LIMIT_ZONE = ZoneId.of("America/Sao_Paulo");

    private final TransferRepository transfers;
    private final AccountService accountService;
    private final LedgerService ledgerService;
    private final Outbox outbox;
    private final TransferLimits limits;
    private final TransactionTemplate transaction;

    public TransferService(
            TransferRepository transfers,
            AccountService accountService,
            LedgerService ledgerService,
            Outbox outbox,
            TransferLimits limits,
            TransactionTemplate transaction) {
        this.transfers = transfers;
        this.accountService = accountService;
        this.ledgerService = ledgerService;
        this.outbox = outbox;
        this.limits = limits;
        this.transaction = transaction;
    }

    /**
     * Transfere uma única vez por chave. Não é @Transactional de propósito: a rejeição precisa estar
     * gravada antes de virar exceção, e a releitura da chave repetida precisa de outra transação.
     */
    public Transfer transfer(String idempotencyKey, CreateTransferRequest request) {
        if (request.payerAccountId().equals(request.payeeAccountId())) {
            throw new ApiException(ErrorCode.SAME_ACCOUNT, "A conta de destino precisa ser diferente da de origem.");
        }
        Transfer transfer = transfers.findByIdempotencyKey(idempotencyKey)
                .orElseGet(() -> executeOnce(idempotencyKey, request));
        return outcomeFor(transfer, request);
    }

    private Transfer executeOnce(String idempotencyKey, CreateTransferRequest request) {
        try {
            return transaction.execute(_ -> execute(idempotencyKey, request));
        } catch (DataIntegrityViolationException ex) {
            // Dois pedidos simultâneos passam pela consulta da chave; o índice único deixa um só gravar.
            // O outro foi desfeito por inteiro e responde com o resultado do vencedor.
            return transfers.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> ex);
        }
    }

    private Transfer execute(String idempotencyKey, CreateTransferRequest request) {
        // Também barra a conta SYSTEM, que para a api não existe
        accountService.getCustomer(request.payerAccountId());
        accountService.getCustomer(request.payeeAccountId());

        // Saldo e soma diária só valem se lidos depois do bloqueio
        Account payer = ledgerService.lockAccounts(request.payerAccountId(), request.payeeAccountId()).stream()
                .filter(account -> account.getId().equals(request.payerAccountId()))
                .findFirst()
                .orElseThrow();

        // O banco guarda microssegundos; sem o corte, a repetição devolveria um horário diferente
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        Transfer transfer = rejectionFor(payer, request.amountCents(), now)
                .map(reason -> Transfer.rejected(idempotencyKey, request, reason, now))
                .orElseGet(() -> Transfer.completed(idempotencyKey, request, moveMoney(request), now));
        // O flush vem antes: quem perde a corrida da chave para aqui e não chega a gravar evento
        transfers.saveAndFlush(transfer);
        TransferEvent event = TransferEvent.of(transfer);
        outbox.append(event.eventId(), event.type(), event.payerAccountId().toString(), event);
        return transfer;
    }

    private UUID moveMoney(CreateTransferRequest request) {
        return ledgerService.post(
                MovementType.TRANSFER, request.payerAccountId(), request.payeeAccountId(), request.amountCents());
    }

    private Optional<ErrorCode> rejectionFor(Account payer, long amountCents, Instant now) {
        if (amountCents > limits.maxAmountCents()) {
            return Optional.of(ErrorCode.TRANSFER_LIMIT_EXCEEDED);
        }
        Instant startOfDay = now.atZone(DAILY_LIMIT_ZONE).toLocalDate().atStartOfDay(DAILY_LIMIT_ZONE).toInstant();
        long sentToday = transfers.sumCompletedSince(payer.getId(), startOfDay);
        // Subtração em vez de soma para não estourar o long com um limite configurado muito alto
        if (amountCents > limits.dailyLimitCents() - sentToday) {
            return Optional.of(ErrorCode.DAILY_LIMIT_EXCEEDED);
        }
        if (amountCents > payer.getBalanceCents()) {
            return Optional.of(ErrorCode.INSUFFICIENT_BALANCE);
        }
        return Optional.empty();
    }

    /** O mesmo caminho serve ao pedido original e à repetição, então as respostas são iguais. */
    private static Transfer outcomeFor(Transfer transfer, CreateTransferRequest request) {
        if (!transfer.matches(request)) {
            throw new ApiException(
                    ErrorCode.IDEMPOTENCY_KEY_REUSED, "Esta Idempotency-Key já foi usada em outra transferência.");
        }
        if (transfer.getStatus() == TransferStatus.REJECTED) {
            throw new ApiException(transfer.getRejectionReason(), rejectionDetail(transfer.getRejectionReason()));
        }
        return transfer;
    }

    // Sem citar valores: o limite e o saldo podem mudar entre o pedido original e a repetição
    private static String rejectionDetail(ErrorCode reason) {
        return switch (reason) {
            case TRANSFER_LIMIT_EXCEEDED -> "O valor passa do limite por transferência.";
            case DAILY_LIMIT_EXCEEDED -> "O valor passa do limite diário de transferências da conta.";
            case INSUFFICIENT_BALANCE -> "O saldo da conta é insuficiente.";
            default -> throw new IllegalStateException("Motivo de rejeição inesperado: " + reason);
        };
    }
}
