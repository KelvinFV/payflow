package com.payflow.shared;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;

/** Recusa escrita por um filtro, no mesmo formato do ApiExceptionHandler, que filtros não alcançam. */
final class ForbiddenResponse {

    private ForbiddenResponse() {}

    /** O detail entra direto no JSON: use só texto fixo, sem aspas nem dados do pedido. */
    static void write(ServerHttpResponse response, String detail) throws IOException {
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        response.getBody().write("""
                {"type":"about:blank","title":"Acesso negado","status":403,"detail":"%s","code":"INVALID_REQUEST"}"""
                .formatted(detail)
                .getBytes(StandardCharsets.UTF_8));
        response.flush();
    }
}
