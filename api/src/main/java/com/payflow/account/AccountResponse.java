package com.payflow.account;

import java.util.UUID;

public record AccountResponse(UUID id, String holderName, String maskedDocument, long balanceCents) {

    static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getHolderName(),
                account.getDocument().masked(),
                account.getBalanceCents());
    }
}
