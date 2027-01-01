package com.payflow.shared;

/** Erro previsto do contrato da api. O detail vai para o cliente, então nunca pode conter o documento. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
