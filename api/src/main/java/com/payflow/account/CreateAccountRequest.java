package com.payflow.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
        // O PostgreSQL recusa o caractere nulo, e os invisíveis (como U+202E) fariam um nome parecer outro
        @NotNull(message = "é obrigatório")
        @Size(max = 120, message = "deve ter no máximo 120 caracteres")
        @Pattern(
                regexp = "(?=.*\\p{L})[^\\p{C}\\p{Zl}\\p{Zp}]*",
                message = "deve ter ao menos uma letra e nenhum caractere de controle ou invisível")
        String holderName,

        // Os dígitos verificadores são conferidos em Cpf
        @NotNull(message = "é obrigatório")
        @Size(max = 14, message = "deve ter no máximo 14 caracteres")
        String document) {

    /** O toString padrão do record mostraria o documento. */
    @Override
    public String toString() {
        return "CreateAccountRequest[dados omitidos]";
    }
}
