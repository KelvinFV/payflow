package com.payflow.support;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gera CPFs fictícios com dígitos válidos. O cálculo é próprio dos testes, para não herdar
 * um eventual erro da classe de produção.
 */
public final class TestCpfs {

    private static final Set<String> USED = new HashSet<>();

    private TestCpfs() {
    }

    /** CPF só com dígitos, nunca repetido na mesma execução. */
    public static synchronized String next() {
        String cpf;
        do {
            // Começa em 1 e termina antes de 999999999 para não cair em sequência repetida
            int base = ThreadLocalRandom.current().nextInt(100_000_000, 999_999_999);
            cpf = withCheckDigits(Integer.toString(base));
        } while (cpf.chars().distinct().count() == 1 || !USED.add(cpf));
        return cpf;
    }

    public static String formatted(String digits) {
        return digits.substring(0, 3) + "." + digits.substring(3, 6) + "."
                + digits.substring(6, 9) + "-" + digits.substring(9);
    }

    public static String masked(String digits) {
        return "***." + digits.substring(3, 6) + "." + digits.substring(6, 9) + "-**";
    }

    /** Troca o último dígito, o que sempre invalida o CPF. */
    public static String withWrongDigit(String digits) {
        int last = digits.charAt(10) - '0';
        return digits.substring(0, 10) + (last + 1) % 10;
    }

    private static String withCheckDigits(String base) {
        String first = base + checkDigit(base);
        return first + checkDigit(first);
    }

    private static int checkDigit(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            sum += (digits.charAt(i) - '0') * (digits.length() + 1 - i);
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
