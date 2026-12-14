package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.Valid;
import org.springframework.core.ResolvableType;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandlerNotFoundException;
import ovh.fahrenheit.commandkit.core.CommandMetadata;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicyException;
import ovh.fahrenheit.commandkit.core.NoResult;

import java.util.Map;
import java.util.UUID;

/** Returns synchronous business results and keeps execution metadata in response headers. */
@RestController
public final class CommandController {

    private final CommandDecoder decoder;

    private final CommandGateway gateway;

    public CommandController(CommandDecoder decoder, CommandGateway gateway) {
        this.decoder = decoder;
        this.gateway = gateway;
    }

    @PostMapping("${commandkit.web.path:/api/commands}")
    public ResponseEntity<?> submit(@Valid @RequestBody CommandEnvelope envelope,
                                    @RequestHeader HttpHeaders headers) {
        var correlation = correlationId(headers);

        if (CommandContext.currentMetadata().isPresent()) {
            return handle(envelope);
        }

        var metadata = new CommandMetadata(correlation, Map.of());

        return CommandContext.withMetadata(metadata, () -> handle(envelope));
    }

    public ResponseEntity<?> handle(CommandEnvelope envelope) {
        var submission = decoder.decode(envelope);
        var execution = gateway.execute(submission);
        var result = execution.result();

        var status = result == NoResult.INSTANCE || (result == null && returnsVoid(submission.command()))
                ? HttpStatus.NO_CONTENT : HttpStatus.OK;

        var response = ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header("Command-Id", execution.receipt().commandId().value().toString())
                .header("Idempotency-Replayed", Boolean.toString(execution.replayed()));

        CommandContext.currentMetadata().ifPresent(metadata ->
                response.header("Correlation-Id", metadata.correlationId().toString()));

        return response.body(status == HttpStatus.NO_CONTENT ? null : result);
    }

    @ExceptionHandler(CommandAccessDeniedException.class)
    public ResponseEntity<Void> denied(CommandAccessDeniedException exception) {
        var status = exception.authenticationRequired() ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;

        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(CommandHandlerNotFoundException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public void missingCommandHandler() {
    }

    @ExceptionHandler(IdempotencyPolicyException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalidRetryKey() {
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflictingRetry() {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static UUID correlationId(HttpHeaders headers) {
        var values = headers.get("Correlation-Id");
        if (values == null) {
            return null;
        }

        if (values.size() == 1) {
            var value = values.getFirst();
            try {
                var id = UUID.fromString(value);
                if (id.toString().equalsIgnoreCase(value)) {
                    return id;
                }
            } catch (IllegalArgumentException ignored) {
                // All malformed headers use the same public error.
            }
        }

        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected one UUID in Correlation-Id");
    }

    private static boolean returnsVoid(Command<?> command) {
        return ResolvableType.forClass(command.getClass()).as(Command.class).resolveGeneric(0) == Void.class;
    }
}
