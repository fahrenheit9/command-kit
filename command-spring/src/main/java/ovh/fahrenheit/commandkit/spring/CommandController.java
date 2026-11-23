package ovh.fahrenheit.commandkit.spring;

import lombok.extern.log4j.Log4j2;

import ovh.fahrenheit.commandkit.core.IdempotentCommandGateway;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * Accepts command envelopes at {@code PUT /command} and returns technical receipts.
 *
 * <p>Validated envelopes are decoded and submitted through the idempotent gateway.
 * Successful submissions, including replays, return HTTP 202.
 *
 * @param <R> the business result handled internally by the gateway
 */
@Log4j2
@RestController
@RequestMapping("/command")
public class CommandController<R> {

    private final CommandDecoder<R> decoder;

    private final IdempotentCommandGateway<R> gateway;

    public CommandController(CommandDecoder<R> decoder, IdempotentCommandGateway<R> gateway) {
        this.decoder = decoder;
        this.gateway = gateway;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CommandResponse handle(@Valid @RequestBody CommandEnvelope envelope) {
        log.debug("Submitting command type={} idempotencyId={}", envelope.type(), envelope.idempotencyId());

        var receipt = gateway.submit(decoder.decode(envelope));

        log.info("Command accepted commandId={} type={}", receipt.commandId().value(), receipt.type());

        return CommandResponse.from(receipt);
    }
}
