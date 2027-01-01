package com.payflow.shared;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Recusa corpos acima de 16 KB antes de qualquer leitura do JSON. Conta os bytes recebidos porque o
 * envio em partes (chunked) não informa Content-Length. Lê no máximo o limite mais um byte, e por
 * isso o 413 não depende de onde o Jackson pararia nem de outro erro do pedido.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BodyLimitFilter extends OncePerRequestFilter {

    private static final int MAX_BODY_BYTES = 16 * 1024;

    private final HandlerExceptionResolver exceptionResolver;

    public BodyLimitFilter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        byte[] body;
        try {
            body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        } catch (IOException ex) {
            // Envio interrompido ou chunk malformado
            reject(request, response, new HttpMessageNotReadableException(
                    "Falha ao ler o corpo", ex, new ServletServerHttpRequest(request)));
            return;
        }
        if (body.length > MAX_BODY_BYTES) {
            reject(request, response, new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE));
            return;
        }
        chain.doFilter(new BufferedBodyRequest(request, body), response);
    }

    // Um filtro roda fora do alcance do ApiExceptionHandler, que só é acionado por este caminho
    private void reject(HttpServletRequest request, HttpServletResponse response, Exception ex) {
        exceptionResolver.resolveException(request, response, null, ex);
    }

    private static final class BufferedBodyRequest extends HttpServletRequestWrapper {

        private final ServletInputStream body;

        BufferedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = new BufferedBody(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return body;
        }
    }

    private static final class BufferedBody extends ServletInputStream {

        private final ByteArrayInputStream bytes;

        BufferedBody(byte[] body) {
            this.bytes = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return bytes.read();
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            return bytes.read(target, offset, length);
        }

        @Override
        public boolean isFinished() {
            return bytes.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException("A api só usa leitura bloqueante");
        }
    }
}
