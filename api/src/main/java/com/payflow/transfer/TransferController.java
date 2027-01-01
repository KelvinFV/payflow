package com.payflow.transfer;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @Operation(summary = "Transfere entre duas contas, uma única vez por Idempotency-Key")
    @ApiResponse(responseCode = "201", description = "Transferência concluída, ou repetição de uma já concluída")
    @ApiResponse(
            responseCode = "400",
            description = "INVALID_REQUEST",
            content = @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "404",
            description = "ACCOUNT_NOT_FOUND",
            content = @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "422",
            description = "SAME_ACCOUNT, IDEMPOTENCY_KEY_REUSED, TRANSFER_LIMIT_EXCEEDED, DAILY_LIMIT_EXCEEDED"
                    + " ou INSUFFICIENT_BALANCE, na propriedade code",
            content = @Content(
                    mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    // Sem produces, o Accept só seria conferido ao escrever a resposta, com o dinheiro já movido
    @PostMapping(path = "/transfers", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TransferResponse create(
            @Parameter(description = "Identifica o pedido. Repita a mesma chave ao tentar de novo.")
            @RequestHeader(name = "Idempotency-Key")
            @Pattern(
                    regexp = "[A-Za-z0-9_-]{1,64}",
                    message = "deve ter de 1 a 64 caracteres entre letras sem acento, números, - e _")
            String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        return TransferResponse.from(transferService.transfer(idempotencyKey, request));
    }
}
