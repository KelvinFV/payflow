package com.payflow.ledger;

import com.payflow.shared.PageQuery;
import com.payflow.shared.PageResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.function.Function;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StatementController {

    private final LedgerService ledgerService;

    public StatementController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping(path = "/accounts/{id}/statement", produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<StatementItemResponse> statement(
            @PathVariable UUID id, @Valid @ParameterObject PageQuery query) {
        return PageResponse.from(ledgerService.statement(id, query.toPageable()), Function.identity());
    }
}
