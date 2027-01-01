package com.payflow.shared;

import org.springframework.core.Ordered;

/**
 * Ordem dos filtros, do primeiro ao último. Ela faz parte da segurança: os cabeçalhos vêm antes para
 * saírem em qualquer recusa; o host, antes do CORS, que confia no Host para reconhecer a mesma origem;
 * e o corpo por último, para só ser lido de quem foi aceito e para o 413 sair com os cabeçalhos de CORS.
 */
final class FilterOrder {

    static final int RESPONSE_HEADERS = Ordered.HIGHEST_PRECEDENCE;
    static final int ALLOWED_HOST = RESPONSE_HEADERS + 1;
    static final int CORS = ALLOWED_HOST + 1;
    static final int BODY_LIMIT = CORS + 1;

    private FilterOrder() {}
}
