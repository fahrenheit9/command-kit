package ovh.fahrenheit.commandkit.core;

import java.util.Map;

/**
 * Selects fields that every observer of this gateway may receive after authorization.
 * Implementations must be thread-safe and side-effect free. Return an empty map for
 * unrecognized commands. Never serialize the whole command or include secrets.
 */
@FunctionalInterface
public interface CommandAuditExtractor {

    CommandAuditExtractor NONE = command -> Map.of();

    Map<String, String> extract(Command<?> command);
}
