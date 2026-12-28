package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.ConstraintViolationException;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicyException;
import tools.jackson.databind.json.JsonMapper;

/** Command-only MVC defaults. Higher-priority host advice can handle specific business failures. */
@RestControllerAdvice(assignableTypes = CommandController.class)
@Order(Ordered.LOWEST_PRECEDENCE)
public class CommandHttpAdvice implements ResponseBodyAdvice<String> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> problem(Exception failure) {
        var status = switch (failure) {
            case CommandAccessDeniedException denied -> denied.authenticationRequired()
                    ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            case IdempotencyConflictException conflict -> HttpStatus.CONFLICT;
            case IdempotencyPolicyException policy -> HttpStatus.BAD_REQUEST;
            case HttpMessageNotReadableException malformed -> HttpStatus.BAD_REQUEST;
            case ConstraintViolationException constraint -> HttpStatus.BAD_REQUEST;
            case CommandValidationException validation -> HttpStatus.BAD_REQUEST;
            case ErrorResponse error when error.getStatusCode().isError() -> error.getStatusCode();
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };

        // Never forward the original ErrorResponse body, exception message or rejected input.
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemDetail.forStatus(status));
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converter) {
        return StringHttpMessageConverter.class.isAssignableFrom(converter);
    }

    @Override
    public String beforeBodyWrite(String body, MethodParameter returnType, MediaType mediaType,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        // MVC's string converter writes raw characters even when JSON was negotiated.
        var json = MediaType.APPLICATION_JSON.includes(mediaType) || "json".equals(mediaType.getSubtypeSuffix());
        if (body != null && json) {
            return JSON.writeValueAsString(body);
        }

        return body;
    }
}
