package com.payflow.ledger;

import com.payflow.shared.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StatementController {

    // Com size até 100, este teto mantém o deslocamento dentro do int que o JPA aceita
    private static final int MAX_PAGE = 1_000_000;

    private final LedgerService ledgerService;

    public StatementController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/accounts/{id}/statement")
    public PageResponse<StatementItemResponse> statement(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "deve ser maior ou igual a 0")
            @Max(value = MAX_PAGE, message = "deve ser no máximo " + MAX_PAGE)
            int page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "deve ser de 1 a 100")
            @Max(value = 100, message = "deve ser de 1 a 100")
            int size) {
        return PageResponse.from(ledgerService.statement(id, page, size), StatementItemResponse::from);
    }
}
