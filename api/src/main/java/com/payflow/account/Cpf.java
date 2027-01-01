package com.payflow.account;

import com.payflow.shared.ApiException;
import com.payflow.shared.ErrorCode;
import java.util.regex.Pattern;

/** CPF válido, guardado só com dígitos. O toString é mascarado para o número nunca vazar em log. */
public record Cpf(String digits) {

    private static final Pattern ACCEPTED = Pattern.compile("[0-9]{11}|[0-9]{3}\\.[0-9]{3}\\.[0-9]{3}-[0-9]{2}");

    public Cpf {
        if (digits == null || !digits.matches("[0-9]{11}") || !hasValidCheckDigits(digits)) {
            throw invalid();
        }
    }

    /** Aceita com ou sem pontuação. */
    public static Cpf parse(String text) {
        if (text == null || !ACCEPTED.matcher(text).matches()) {
            throw invalid();
        }
        return new Cpf(text.replaceAll("[.-]", ""));
    }

    public String masked() {
        return "***." + digits.substring(3, 6) + "." + digits.substring(6, 9) + "-**";
    }

    @Override
    public String toString() {
        return masked();
    }

    private static boolean hasValidCheckDigits(String digits) {
        // Sequências como 111.111.111-11 passam na conta, mas não são CPFs emitidos
        boolean allEqual = digits.chars().distinct().count() == 1;
        return !allEqual
                && checkDigit(digits, 9) == digits.charAt(9) - '0'
                && checkDigit(digits, 10) == digits.charAt(10) - '0';
    }

    /** Módulo 11 sobre os primeiros {@code length} dígitos, com pesos de length + 1 até 2. */
    private static int checkDigit(String digits, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (digits.charAt(i) - '0') * (length + 1 - i);
        }
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.INVALID_REQUEST, "document: CPF inválido");
    }
}
