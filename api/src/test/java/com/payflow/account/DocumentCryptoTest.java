package com.payflow.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.payflow.support.TestKeys;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentCryptoTest {

    private static final String DIGITS = "12345678909";
    private static final CryptoKeys KEYS =
            new CryptoKeys(TestKeys.TEST_ONLY_DATA_KEY, TestKeys.TEST_ONLY_HASH_KEY);

    private final DocumentConverter converter = new DocumentConverter(new DocumentCipher(KEYS));

    @Test
    void roundTrip() {
        String stored = converter.convertToDatabaseColumn(new Cpf(DIGITS));

        assertThat(stored).startsWith("v1:").doesNotContain(DIGITS);
        assertThat(converter.convertToEntityAttribute(stored)).isEqualTo(new Cpf(DIGITS));
    }

    @Test
    void keepsNullForSystemAccount() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }

    @Test
    void sameDocumentNeverRepeatsNonceOrCipherText() {
        Set<String> stored = new HashSet<>();
        Set<String> nonces = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String value = converter.convertToDatabaseColumn(new Cpf(DIGITS));
            stored.add(value);
            nonces.add(Arrays.toString(Arrays.copyOf(payload(value), 12)));
        }
        assertThat(stored).hasSize(200);
        assertThat(nonces).hasSize(200);
    }

    @Test
    void rejectsChangeInAnyByte() {
        String stored = converter.convertToDatabaseColumn(new Cpf(DIGITS));
        for (int i = 0; i < payload(stored).length; i++) {
            byte[] changed = payload(stored);
            changed[i] ^= 1;
            assertRejected("v1:" + Base64.getEncoder().encodeToString(changed));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 5, 12, 20, 38})
    void rejectsTruncatedValue(int length) {
        byte[] payload = payload(converter.convertToDatabaseColumn(new Cpf(DIGITS)));
        assertRejected("v1:" + Base64.getEncoder().encodeToString(Arrays.copyOf(payload, length)));
    }

    @Test
    void rejectsUnknownVersionAndPlainText() {
        String stored = converter.convertToDatabaseColumn(new Cpf(DIGITS));

        assertRejected("v2:" + stored.substring(3));
        assertRejected("V1:" + stored.substring(3));
        assertRejected(stored.substring(3));
        assertRejected(DIGITS);
        assertRejected("v1:" + DIGITS);
        assertRejected("v1:###" + DIGITS);
    }

    @Test
    void rejectsValueFromAnotherKey() {
        CryptoKeys otherKeys = new CryptoKeys(
                TestKeys.encode("outra-chave-so-para-teste-000003"), TestKeys.TEST_ONLY_HASH_KEY);

        assertRejected(new DocumentCipher(otherKeys).encrypt(DIGITS));
    }

    @Test
    void hashIsStableAndDependsOnKey() {
        DocumentHasher hasher = new DocumentHasher(KEYS);
        DocumentHasher otherHasher = new DocumentHasher(new CryptoKeys(
                TestKeys.TEST_ONLY_DATA_KEY, TestKeys.encode("outra-chave-so-para-teste-000003")));
        String hash = hasher.hash(Cpf.parse(DIGITS));

        assertThat(hash).matches("[0-9a-f]{64}")
                .isEqualTo(hasher.hash(Cpf.parse("123.456.789-09")))
                .isNotEqualTo(otherHasher.hash(Cpf.parse(DIGITS)))
                .isNotEqualTo(hasher.hash(Cpf.parse("98765432100")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "   ", "isto nao e base64!", "chave-em-texto-puro-so-de-teste0",
        "Y3VydGE=", // 5 bytes
        "Y2hhdmUtZGUtMTYtYnl0ZQ==", // 16 bytes
        "Y2hhdmUtc28tcGFyYS10ZXN0ZS1jb20tMzMtYnl0ZXMh" // 33 bytes
    })
    void rejectsMissingOrWrongSizeKeys(String badKey) {
        assertKeysRejected(badKey, TestKeys.TEST_ONLY_HASH_KEY, "PAYFLOW_DATA_KEY");
        assertKeysRejected(TestKeys.TEST_ONLY_DATA_KEY, badKey, "PAYFLOW_HASH_KEY");
    }

    @Test
    void rejectsEqualKeys() {
        assertKeysRejected(
                TestKeys.TEST_ONLY_DATA_KEY, TestKeys.TEST_ONLY_DATA_KEY, "PAYFLOW_DATA_KEY");
    }

    @Test
    void keysToStringDoesNotShowKeys() {
        assertThat(KEYS.toString())
                .doesNotContain(TestKeys.TEST_ONLY_DATA_KEY, TestKeys.TEST_ONLY_HASH_KEY);
    }

    private void assertRejected(String stored) {
        Throwable error = catchThrowable(() -> converter.convertToEntityAttribute(stored));

        assertThat(error).as("valor adulterado aceito").isInstanceOf(IllegalStateException.class);
        String trace = stackTrace(error);
        assertThat(trace).doesNotContain(DIGITS, "123.456.789-09");
        if (stored.length() > 3) {
            assertThat(trace).doesNotContain(stored, stored.substring(3));
        }
    }

    private static void assertKeysRejected(String dataKey, String hashKey, String variable) {
        Throwable error = catchThrowable(() -> new CryptoKeys(dataKey, hashKey));

        assertThat(error).isInstanceOf(IllegalStateException.class).hasMessageContaining(variable);
        // A pilha inteira, porque a causa também vai para o log
        String trace = stackTrace(error);
        for (String key : new String[] {dataKey, hashKey}) {
            if (!key.isBlank()) {
                assertThat(trace).doesNotContain(key);
            }
        }
    }

    private static byte[] payload(String stored) {
        return Base64.getDecoder().decode(stored.substring(3));
    }

    private static String stackTrace(Throwable error) {
        StringWriter out = new StringWriter();
        error.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
