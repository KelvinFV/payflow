package com.payflow.account;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.hibernate.annotations.Immutable;
import org.springframework.stereotype.Component;

/** Cifra o CPF ao gravar e decifra ao ler. É imutável para o Hibernate não cifrar de novo só para copiar o valor. */
@Component
@Converter
@Immutable
public class DocumentConverter implements AttributeConverter<Cpf, String> {

    private final DocumentCipher cipher;

    public DocumentConverter(DocumentCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(Cpf cpf) {
        return cpf == null ? null : cipher.encrypt(cpf.digits());
    }

    @Override
    public Cpf convertToEntityAttribute(String stored) {
        return stored == null ? null : new Cpf(cipher.decrypt(stored));
    }
}
