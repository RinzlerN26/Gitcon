package com.connector.gitcon.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.connector.gitcon.dto.response.ErrorResponse;
import java.time.LocalDateTime;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

        @Override
        protected ResponseEntity<Object> handleExceptionInternal(
                        Exception ex,
                        Object body,
                        HttpHeaders headers,
                        HttpStatusCode statusCode,
                        WebRequest request) {

                if (statusCode.is5xxServerError()) {
                        log.error("Request failed", ex);
                }

                return ResponseEntity.status(statusCode)
                                .headers(headers)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(new ErrorResponse(
                                                LocalDateTime.now(),
                                                statusCode.value(),
                                                messageFor(ex, statusCode)));
        }

        private String messageFor(Exception ex, HttpStatusCode statusCode) {

                if (ex instanceof MethodArgumentNotValidException invalid) {
                        return invalid.getBindingResult()
                                        .getAllErrors()
                                        .stream()
                                        .map(ObjectError::getDefaultMessage)
                                        .distinct()
                                        .sorted()
                                        .collect(Collectors.joining("; "));
                }

                if (ex instanceof HttpMessageNotReadableException) {
                        return "Request body is missing or malformed";
                }

                HttpStatus status = HttpStatus.resolve(statusCode.value());

                return status == null || status.is5xxServerError()
                                ? "Something went wrong"
                                : status.getReasonPhrase();
        }

        @ExceptionHandler(GithubApiException.class)
        public ResponseEntity<?> handleGithubException(GithubApiException ex) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                                new ErrorResponse(
                                                LocalDateTime.now(),
                                                HttpStatus.BAD_GATEWAY.value(),
                                                ex.getMessage()));
        }

        @ExceptionHandler(AiAnalysisException.class)
        public ResponseEntity<?> handleAiAnalysisException(AiAnalysisException ex) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                                new ErrorResponse(
                                                LocalDateTime.now(),
                                                HttpStatus.BAD_GATEWAY.value(),
                                                ex.getMessage()));
        }

        @ExceptionHandler(UpstreamTimeoutException.class)
        public ResponseEntity<?> handleUpstreamTimeoutException(UpstreamTimeoutException ex) {
                return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(
                                new ErrorResponse(
                                                LocalDateTime.now(),
                                                HttpStatus.GATEWAY_TIMEOUT.value(),
                                                ex.getMessage()));
        }

        @ExceptionHandler(AuthenticationException.class)
        public ResponseEntity<?> handleAuthenticationException(AuthenticationException ex) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(new ErrorResponse(
                                                LocalDateTime.now(),
                                                HttpStatus.UNAUTHORIZED.value(),
                                                "Authentication required"));
        }

        @ExceptionHandler(Exception.class)
        public ResponseEntity<?> handleGenericException(Exception ex) {
                log.error("Unhandled exception", ex);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                                new ErrorResponse(
                                                LocalDateTime.now(),
                                                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                                                "Something went wrong"));
        }

        @ExceptionHandler(CustomServiceException.class)
        public ResponseEntity<?> handleCustomException(CustomServiceException ex) {
                HttpStatus status = ex.getStatus();

                return ResponseEntity.status(status).body(
                                new ErrorResponse(
                                                LocalDateTime.now(),
                                                status.value(),
                                                ex.getMessage()));
        }
}