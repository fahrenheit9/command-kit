package ovh.fahrenheit.commandkit.spring;

import ovh.fahrenheit.commandkit.core.CommandReceipt;

import java.time.Instant;
import java.util.UUID;

/**
 * Exposes a technical command receipt as an HTTP response body.
 *
 * @param commandId the server-generated execution UUID
 * @param idempotencyId the client retry UUID
 * @param type the external command type name
 * @param status the acceptance status, currently {@code ACCEPTED}
 * @param acceptedAt the original acceptance time
 */
public record CommandResponse(UUID commandId, UUID idempotencyId, String type, String status, Instant acceptedAt) {
    public static CommandResponse from(CommandReceipt receipt) {
        return new CommandResponse(receipt.commandId().value(), receipt.idempotencyKey().value(),
                receipt.type(), "ACCEPTED", receipt.acceptedAt());
    }
}
