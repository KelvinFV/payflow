package com.payflow.account;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account")
public class Account {

    /** Conta SYSTEM criada pela migração V1. */
    public static final UUID SYSTEM_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AccountType type;

    @Column(nullable = false)
    private String holderName;

    @Convert(converter = DocumentConverter.class)
    @Column(name = "document_encrypted", updatable = false)
    private Cpf document;

    @Column(updatable = false)
    private String documentHash;

    @Column(nullable = false)
    private long balanceCents;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Account() {
        // exigido pelo JPA
    }

    /** Conta de cliente, sempre com saldo zero: dinheiro só entra pelo livro-razão. */
    Account(String holderName, Cpf document, String documentHash) {
        this.type = AccountType.CUSTOMER;
        this.holderName = holderName;
        this.document = document;
        this.documentHash = documentHash;
        this.createdAt = Instant.now();
    }

    /** Só o LedgerService deve chamar, junto com o lançamento e com a linha bloqueada. */
    public void applyEntry(long amountCents) {
        long newBalance = Math.addExact(balanceCents, amountCents);
        if (type == AccountType.CUSTOMER && newBalance < 0) {
            throw new IllegalStateException("O lançamento deixaria a conta com saldo negativo");
        }
        balanceCents = newBalance;
    }

    public UUID getId() {
        return id;
    }

    public String getHolderName() {
        return holderName;
    }

    public Cpf getDocument() {
        return document;
    }

    public long getBalanceCents() {
        return balanceCents;
    }
}
