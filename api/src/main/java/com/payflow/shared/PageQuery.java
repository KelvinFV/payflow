package com.payflow.shared;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** Parâmetros page e size da URL, com as mesmas regras em toda lista paginada. */
public record PageQuery(
        @Schema(defaultValue = "0")
        @Min(value = 0, message = "deve ser maior ou igual a 0")
        @Max(value = MAX_PAGE, message = "deve ser no máximo " + MAX_PAGE)
        Integer page,

        @Schema(defaultValue = "20")
        @Min(value = 1, message = "deve ser de 1 a 100")
        @Max(value = 100, message = "deve ser de 1 a 100")
        Integer size) {

    // Com size até 100, este teto mantém o deslocamento dentro do int que o JPA aceita
    private static final int MAX_PAGE = 1_000_000;

    public PageQuery {
        page = page == null ? 0 : page;
        size = size == null ? 20 : size;
    }

    /** A ordem fica na consulta de cada repositório. */
    public Pageable toPageable() {
        return PageRequest.of(page, size);
    }
}
