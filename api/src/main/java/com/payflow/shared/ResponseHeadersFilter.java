package com.payflow.shared;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Primeiro da cadeia, para os cabeçalhos saírem também nos erros que nascem em outro filtro. */
@Component
@Order(FilterOrder.RESPONSE_HEADERS)
public class ResponseHeadersFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        // Impede que outro site abra o Swagger num iframe e induza cliques nele
        response.setHeader("X-Frame-Options", "DENY");
        // Nomes e saldos não devem ficar no cache do navegador
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        chain.doFilter(request, response);
    }
}
