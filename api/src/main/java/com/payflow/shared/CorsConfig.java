package com.payflow.shared;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Libera a api para uma única origem, a do web. É um filtro, e não a configuração do Spring MVC, para
 * valer também no 413 do BodyLimitFilter: sem os cabeçalhos, o navegador esconderia o erro do web.
 */
@Configuration
class CorsConfig {

    /** Como o navegador envia: esquema, host e porta, sem barra no fim. */
    private static final Pattern ORIGIN = Pattern.compile("https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?");

    @Bean
    FilterRegistrationBean<CorsFilter> corsFilter(@Value("${payflow.web.origin}") String origin) {
        if (!ORIGIN.matcher(origin).matches()) {
            throw new IllegalStateException("PAYFLOW_WEB_ORIGIN precisa ser uma única origem, como"
                    + " http://localhost:3000, sem *, sem caminho e sem barra no fim");
        }
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(origin));
        cors.setAllowedMethods(List.of("GET", "POST"));
        cors.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT, "Idempotency-Key"));
        cors.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/accounts/**", cors);
        source.registerCorsConfiguration("/transfers/**", cors);

        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new ProblemCorsProcessor());
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(FilterOrder.CORS);
        return registration;
    }

    /** A recusa padrão é um texto solto; aqui ela segue o formato dos outros erros. */
    private static final class ProblemCorsProcessor extends DefaultCorsProcessor {

        @Override
        protected void rejectRequest(ServerHttpResponse response) throws IOException {
            ForbiddenResponse.write(response, "A api não aceita esta origem, método ou cabeçalho.");
        }
    }
}
