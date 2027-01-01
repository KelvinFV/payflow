package com.payflow.shared;

import java.net.URI;
import java.util.stream.Collectors;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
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

    /** Parâmetro da URL que o Tomcat não consegue decodificar, como ?page=%zz. */
    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<Object> handleMalformedParameter(InvalidParameterException ex) {
        return problem(
                ErrorCode.INVALID_REQUEST.status(),
                ErrorCode.INVALID_REQUEST,
                "A URL tem um parâmetro malformado.",
                new HttpHeaders());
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
            case 413 -> "Corpo grande demais";
            case 415 -> "Tipo de conteúdo não aceito";
            case 422 -> "Operação recusada";
            case 500 -> "Erro interno";
            default -> "Requisição inválida";
        };
    }

    private static String detailFor(Exception ex, HttpStatusCode status) {
        return switch (ex) {
            case MethodArgumentNotValidException invalid -> invalid.getFieldErrors().stream()
                    // A mensagem padrão de uma falha de conversão cita classes do Java
                    .map(error -> error.getField() + ": "
                            + (error.isBindingFailure() ? "valor inválido" : error.getDefaultMessage()))
                    .sorted()
                    .collect(Collectors.joining("; "));
            case HandlerMethodValidationException invalid -> invalid.getParameterValidationResults().stream()
                    .flatMap(result -> result.getResolvableErrors().stream()
                            .map(error -> nameOf(error, result.getMethodParameter())
                                    + ": " + error.getDefaultMessage()))
                    .sorted()
                    .collect(Collectors.joining("; "));
            case MissingRequestHeaderException missing -> missing.getHeaderName() + ": é obrigatório";
            case MethodArgumentTypeMismatchException mismatch -> mismatch.getName() + ": valor inválido";
            case HttpMessageNotReadableException _ ->
                    "O corpo da requisição está ausente, não é um JSON válido ou tem um campo com tipo errado.";
            default -> switch (status.value()) {
                case 404 -> "Esta rota não existe.";
                case 405 -> "Esta rota não aceita o método usado.";
                case 406 -> "A api responde apenas em JSON.";
                case 413 -> "O corpo da requisição passa de 16 KB.";
                case 415 -> "Envie o corpo como application/json.";
                default -> "A requisição é inválida.";
            };
        };
    }

    /** Nome que o cliente conhece: o do campo do corpo, o do cabeçalho ou o do parâmetro. */
    private static String nameOf(MessageSourceResolvable error, MethodParameter parameter) {
        if (error instanceof FieldError fieldError) {
            return fieldError.getField();
        }
        RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
        return header != null ? header.name() : parameter.getParameterName();
    }
}
