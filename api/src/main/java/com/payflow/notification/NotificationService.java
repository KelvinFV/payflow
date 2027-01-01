package com.payflow.notification;

import com.payflow.account.AccountService;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final AccountService accountService;
    private final JdbcClient jdbc;

    public NotificationService(
            NotificationRepository notifications, AccountService accountService, JdbcClient jdbc) {
        this.notifications = notifications;
        this.accountService = accountService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page<Notification> list(UUID accountId, Pageable pageable) {
        accountService.getCustomer(accountId);
        return notifications.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, pageable);
    }

    /** Grava todas as notificações do evento ou nenhuma. Repetir o mesmo evento não muda nada. */
    @Transactional
    public void record(TransferNotice notice) {
        if (notice.rejectionReason() != null) {
            insert(notice, notice.payerAccountId(), NotificationType.TRANSFER_REJECTED);
        } else {
            insert(notice, notice.payerAccountId(), NotificationType.TRANSFER_SENT);
            insert(notice, notice.payeeAccountId(), NotificationType.TRANSFER_RECEIVED);
        }
    }

    private void insert(TransferNotice notice, UUID accountId, NotificationType type) {
        // Consultar antes não bastaria: duas entregas simultâneas passariam pela consulta
        jdbc.sql("""
                INSERT INTO notification
                    (id, event_id, account_id, type, transfer_id, amount_cents, rejection_reason, created_at)
                VALUES (:id, :eventId, :accountId, :type, :transferId, :amountCents, :rejectionReason, :createdAt)
                ON CONFLICT (event_id, account_id) DO NOTHING
                """)
                .param("id", UUID.randomUUID())
                .param("eventId", notice.eventId())
                .param("accountId", accountId)
                .param("type", type.name())
                .param("transferId", notice.transferId())
                .param("amountCents", notice.amountCents())
                .param("rejectionReason", notice.rejectionReason() == null ? null : notice.rejectionReason().name())
                .param("createdAt", notice.occurredAt().atOffset(ZoneOffset.UTC))
                .update();
    }
}
