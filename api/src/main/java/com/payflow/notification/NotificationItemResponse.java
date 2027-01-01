package com.payflow.notification;

import java.time.Instant;
import java.util.UUID;

/** amountCents é sempre positivo; o sentido está no type. */
public record NotificationItemResponse(
        UUID id,
        NotificationType type,
        UUID transferId,
        long amountCents,
        RejectionReason rejectionReason,
        Instant createdAt) {

    static NotificationItemResponse from(Notification notification) {
        return new NotificationItemResponse(
                notification.getId(),
                notification.getType(),
                notification.getTransferId(),
                notification.getAmountCents(),
                notification.getRejectionReason(),
                notification.getCreatedAt());
    }
}
