package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.Valid;
import org.springframework.core.ResolvableType;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandlerNotFoundException;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicyException;
import ovh.fahrenheit.commandkit.core.NoResult;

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
    public ResponseEntity<?> handle(@Valid @RequestBody CommandEnvelope envelope) {
        var submission = decoder.decode(envelope);
        var execution = gateway.execute(submission);
        var result = execution.result();

        var status = result == NoResult.INSTANCE || (result == null && returnsVoid(submission.command()))
                ? HttpStatus.NO_CONTENT : HttpStatus.OK;

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header("Command-Id", execution.receipt().commandId().value().toString())
                .header("Idempotency-Replayed", Boolean.toString(execution.replayed()))
                .body(status == HttpStatus.NO_CONTENT ? null : result);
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

    private static boolean returnsVoid(Command<?> command) {
        return ResolvableType.forClass(command.getClass()).as(Command.class).resolveGeneric(0) == Void.class;
    }
}
