package com.payflow.shared;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Só atende pelos nomes configurados. Sem isto, um site poderia apontar o próprio domínio para
 * 127.0.0.1 (DNS rebinding): Host e Origin seriam iguais, e o CORS trataria como mesma origem.
 */
@Component
@Order(FilterOrder.ALLOWED_HOST)
public class AllowedHostFilter extends OncePerRequestFilter {

    /** Nome ou IPv4, ou IPv6 entre colchetes; sem porta e sem curinga. */
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]+|\\[[0-9A-Fa-f:.]+]");

    private final Set<String> allowedHosts;

    public AllowedHostFilter(@Value("${payflow.web.allowed-hosts}") List<String> allowedHosts) {
        if (allowedHosts.isEmpty() || !allowedHosts.stream().allMatch(host -> HOST.matcher(host.strip()).matches())) {
            throw new IllegalStateException("PAYFLOW_ALLOWED_HOSTS precisa ser uma lista separada por vírgulas,"
                    + " como localhost,127.0.0.1,[::1], sem * e sem porta");
        }
        this.allowedHosts = allowedHosts.stream()
                .map(host -> host.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Sem Host (possível em HTTP/1.0), o getServerName devolveria o nome da própria máquina
        if (request.getHeader(HttpHeaders.HOST) == null
                || !allowedHosts.contains(request.getServerName().toLowerCase(Locale.ROOT))) {
            ForbiddenResponse.write(new ServletServerHttpResponse(response), "A api não atende por este endereço.");
            return;
        }
        chain.doFilter(request, response);
    }
}
