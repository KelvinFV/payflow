package com.payflow.shared;

import java.net.URI;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Traduz todo erro para Problem Details (RFC 9457) com a propriedade extra "code". */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex) {
        return problem(ex.code().status(), ex.code(), ex.getMessage(), new HttpHeaders());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex) {
        return internalError(ex, new HttpHeaders());
    }

    /**
     * Todos os erros do próprio Spring MVC passam por aqui. O texto original é descartado porque
     * pode trazer o valor rejeitado (o documento) ou nomes de classes.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            return internalError(ex, headers);
        }
        return problem(status, ErrorCode.INVALID_REQUEST, detailFor(ex, status), headers);
    }

    private static ResponseEntity<Object> internalError(Exception ex, HttpHeaders headers) {
        log.error("Erro inesperado ao atender a requisição", ex);
        return problem(
                ErrorCode.INTERNAL_ERROR.status(),
                ErrorCode.INTERNAL_ERROR,
                "Ocorreu um erro inesperado. Tente novamente mais tarde.",
                headers);
    }

    private static ResponseEntity<Object> problem(
            HttpStatusCode status, ErrorCode code, String detail, HttpHeaders headers) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(titleFor(status));
        problem.setProperty("code", code.name());
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static String titleFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> "Não encontrado";
            case 405 -> "Método não permitido";
            case 406 -> "Formato de resposta não aceito";
            case 409 -> "Conflito";
            case 415 -> "Tipo de conteúdo não aceito";
            case 500 -> "Erro interno";
            default -> "Requisição inválida";
        };
    }

    private static String detailFor(Exception ex, HttpStatusCode status) {
        return switch (ex) {
            case MethodArgumentNotValidException invalid -> invalid.getFieldErrors().stream()
                    .map(error -> error.getField() + ": " + error.getDefaultMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            case HandlerMethodValidationException invalid -> invalid.getParameterValidationResults().stream()
                    .flatMap(result -> result.getResolvableErrors().stream()
                            .map(error -> result.getMethodParameter().getParameterName()
                                    + ": " + error.getDefaultMessage()))
                    .sorted()
                    .collect(Collectors.joining("; "));
            case MethodArgumentTypeMismatchException mismatch -> mismatch.getName() + ": valor inválido";
            case HttpMessageNotReadableException _ -> "O corpo da requisição está ausente ou não é um JSON válido.";
            default -> switch (status.value()) {
                case 404 -> "Esta rota não existe.";
                case 405 -> "Esta rota não aceita o método usado.";
                case 406 -> "A api responde apenas em JSON.";
                case 415 -> "Envie o corpo como application/json.";
                default -> "A requisição é inválida.";
            };
        };
    }
}
