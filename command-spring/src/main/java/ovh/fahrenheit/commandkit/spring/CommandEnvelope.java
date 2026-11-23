package ovh.fahrenheit.commandkit.spring;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Carries a command payload and its client retry key over HTTP.
 *
 * @param type the registered external command type name
 * @param data the business payload, which the decoder requires to be a JSON object
 * @param idempotencyId the client UUID reused when retrying the same command
 */
public record CommandEnvelope(
        @NotBlank(message = "Command type is required") String type,
        @NotNull(message = "Command data is required") JsonNode data,
        @NotNull(message = "Idempotency ID is required") UUID idempotencyId) {
}
