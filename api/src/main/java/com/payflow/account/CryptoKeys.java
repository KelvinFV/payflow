package com.payflow.account;

import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Valida as chaves na subida, para a api não começar a gravar documentos com configuração errada. */
@Component
public class CryptoKeys {

    private static final int KEY_BYTES = 32;

    private final SecretKey dataKey;
    private final SecretKey hashKey;

    public CryptoKeys(
            @Value("${payflow.crypto.data-key}") String dataKey,
            @Value("${payflow.crypto.hash-key}") String hashKey) {
        byte[] dataBytes = decode("PAYFLOW_DATA_KEY", dataKey);
        byte[] hashBytes = decode("PAYFLOW_HASH_KEY", hashKey);
        if (Arrays.equals(dataBytes, hashBytes)) {
            throw new IllegalStateException("PAYFLOW_DATA_KEY e PAYFLOW_HASH_KEY precisam ser diferentes");
        }
        this.dataKey = new SecretKeySpec(dataBytes, "AES");
        this.hashKey = new SecretKeySpec(hashBytes, "HmacSHA256");
    }

    SecretKey dataKey() {
        return dataKey;
    }

    SecretKey hashKey() {
        return hashKey;
    }

    private static byte[] decode(String name, String value) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException _) {
            // A causa fica de fora porque a mensagem dela cita um caractere da chave
            bytes = new byte[0];
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalStateException(name + " precisa ser o Base64 de exatamente " + KEY_BYTES + " bytes");
        }
        return bytes;
    }
}
