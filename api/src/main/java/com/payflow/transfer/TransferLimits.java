package com.payflow.transfer;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Validados na subida: um limite zerado ou negativo barraria toda transferência. */
@Validated
@ConfigurationProperties("payflow.transfer")
public record TransferLimits(
        @Positive(message = "precisa ser positivo") long maxAmountCents,
        @Positive(message = "precisa ser positivo") long dailyLimitCents) {}
