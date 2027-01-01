package ovh.fahrenheit.writ.spring.web;

import ovh.fahrenheit.writ.spring.CommandAccessDeniedException;

import jakarta.validation.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import ovh.fahrenheit.writ.core.CommandValidationException;
import ovh.fahrenheit.writ.core.IdempotencyConflictException;
import ovh.fahrenheit.writ.core.IdempotencyPolicyException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

/** Command-only MVC defaults. Higher-priority host advice can handle specific business failures. */
@RestControllerAdvice(assignableTypes = CommandController.class)
@Order(Ordered.LOWEST_PRECEDENCE)
public class CommandHttpAdvice implements ResponseBodyAdvice<String> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Logger log = LoggerFactory.getLogger(CommandHttpAdvice.class);

    private final @Nullable ValidationFeedback feedback;

    public CommandHttpAdvice() {
        this(false, JSON, null);
    }

    @Autowired
    public CommandHttpAdvice(@Value("${writ.web.validation-details:false}") boolean enabled,
                             ObjectMapper mapper, @Nullable CommandValidationCodeMapper codes) {
        feedback = enabled ? new ValidationFeedback(mapper, codes) : null;
    }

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

        var body = ProblemDetail.forStatus(status);
        if (status.value() == 500) {
            report(failure);
        } else if (status.value() == 400 && feedback != null) {
            try {
                feedback.apply(body, failure, attribute(CommandController.COMMAND_TYPE));
            } catch (RuntimeException unavailable) {
                // A custom mapper must never turn a validation failure into an unhandled exception.
                log.warn("Command validation feedback unavailable, returning a generic HTTP 400");
            }
        }

        // Never forward the original ErrorResponse body, exception message or rejected input.
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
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

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static Object attribute(String name) {
        var request = RequestContextHolder.getRequestAttributes();

        return request == null ? null : request.getAttribute(name, RequestAttributes.SCOPE_REQUEST);
    }

    private static void report(Exception failure) {
        var correlation = attribute(CommandController.CORRELATION);
        Throwable cause = failure;
        for (int depth = 0; depth < 16 && cause.getCause() != null; depth++) {
            cause = cause.getCause();
        }

        // Format code locations only. Passing a Throwable to SLF4J would include messages and suppressed causes.
        var locations = Arrays.stream(cause.getStackTrace()).limit(12)
                .map(frame -> frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber())
                .collect(Collectors.joining(" <- "));
        log.error("Unexpected command HTTP failure correlationId={} cause={} locations={}",
                correlation instanceof UUID id ? id : "unavailable", cause.getClass().getName(), locations);
    }
}
