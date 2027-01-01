package com.payflow.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import com.payflow.support.TestCpfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CpfTest {

    private static final String DIGITS = "12345678909";
    private static final String FORMATTED = "123.456.789-09";

    @ParameterizedTest
    @ValueSource(strings = {DIGITS, FORMATTED})
    void acceptsBothFormats(String text) {
        Cpf cpf = Cpf.parse(text);

        assertThat(cpf.digits()).isEqualTo(DIGITS);
        assertThat(cpf.masked()).isEqualTo("***.456.789-**");
    }

    @Test
    void acceptsGeneratedCpfs() {
        for (int i = 0; i < 1000; i++) {
            String digits = TestCpfs.next();
            assertThat(Cpf.parse(digits).digits()).isEqualTo(digits);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "12345678900", "12345678919", "123.456.789-00", "00000000000", "111.111.111-11",
        "1234567890", "123456789090", "123.456.78909", " 12345678909", "1234567890a",
        "\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669\u0660\u0669"
    })
    void rejectsInvalidWithoutEchoingIt(String text) {
        Throwable error = catchThrowable(() -> Cpf.parse(text));

        assertThat(error).isInstanceOf(ApiException.class);
        assertThat(((ApiException) error).code()).isEqualTo(ErrorCode.INVALID_REQUEST);
        if (text != null && !text.isEmpty()) {
            assertThat(error).hasStackTraceContaining("ApiException");
            assertThat(error.getMessage()).doesNotContain(text);
        }
    }

    @Test
    void toStringNeverShowsDocument() {
        Cpf cpf = Cpf.parse(DIGITS);

        assertThat(cpf.toString()).isEqualTo("***.456.789-**");
        for (String document : new String[] {DIGITS, FORMATTED}) {
            assertThat(new CreateAccountRequest("Titular", document).toString())
                    .doesNotContain(DIGITS, FORMATTED);
        }
        Account account = new Account("Titular", cpf, "hash");
        assertThat(account.toString()).doesNotContain(DIGITS, FORMATTED);
        assertThat(AccountResponse.from(account).toString()).doesNotContain(DIGITS, FORMATTED);
    }
}
