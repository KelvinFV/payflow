package com.payflow.support;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Chaves fixas só de teste. Não protegem nada e nunca devem ser usadas fora daqui. */
public final class TestKeys {

    public static final String TEST_ONLY_DATA_KEY = encode("chave-de-dados-so-para-teste-001");
    public static final String TEST_ONLY_HASH_KEY = encode("chave-de-hash--so-para-teste-002");

    private TestKeys() {
    }

    public static String encode(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.US_ASCII));
    }
}
