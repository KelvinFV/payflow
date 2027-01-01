package com.payflow.account;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import org.springframework.stereotype.Component;

/**
 * O texto cifrado muda a cada gravação, então a unicidade depende deste hash. É HMAC, e não
 * SHA-256 puro, porque existem poucos CPFs possíveis e sem a chave daria para testar todos.
 */
@Component
public class DocumentHasher {

    private final CryptoKeys keys;

    public DocumentHasher(CryptoKeys keys) {
        this.keys = keys;
    }

    public String hash(Cpf cpf) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(keys.hashKey());
            return HexFormat.of().formatHex(mac.doFinal(cpf.digits().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Falha ao calcular o hash do documento", ex);
        }
    }
}
