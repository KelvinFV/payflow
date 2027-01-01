package com.payflow.account;

import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private static final String DOCUMENT_UNIQUE_CONSTRAINT = "account_document_hash_key";

    private final AccountRepository accounts;
    private final DocumentHasher hasher;

    public AccountService(AccountRepository accounts, DocumentHasher hasher) {
        this.accounts = accounts;
        this.hasher = hasher;
    }

    @Transactional(readOnly = true)
    public Page<Account> listCustomers(Pageable pageable) {
        return accounts.findByTypeOrderByCreatedAtAscIdAsc(AccountType.CUSTOMER, pageable);
    }

    /** A conta SYSTEM é tratada como inexistente. */
    @Transactional(readOnly = true)
    public Account getCustomer(UUID id) {
        return accounts.findByIdAndType(id, AccountType.CUSTOMER)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_FOUND, "Conta não encontrada."));
    }

    @Transactional
    public Account create(String holderName, String document) {
        Cpf cpf = Cpf.parse(document);
        String hash = hasher.hash(cpf);
        if (accounts.existsByDocumentHash(hash)) {
            throw documentAlreadyRegistered();
        }
        try {
            return accounts.saveAndFlush(new Account(holderName.strip(), cpf, hash));
        } catch (DataIntegrityViolationException ex) {
            // Dois cadastros simultâneos passam pela consulta acima; quem decide é o índice único
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && DOCUMENT_UNIQUE_CONSTRAINT.equals(violation.getConstraintName())) {
                throw documentAlreadyRegistered();
            }
            throw ex;
        }
    }

    private static ApiException documentAlreadyRegistered() {
        return new ApiException(
                ErrorCode.DOCUMENT_ALREADY_REGISTERED, "Já existe uma conta com o documento informado.");
    }
}
