package ovh.fahrenheit.commandkit.core;

import java.util.Map;
import java.util.UUID;

/**
 * A synchronous gateway notification without the payload, result, retry key or exception.
 * The attempt ID is fresh even on replay. The execution ID comes from the receipt on
 * RETURNED or REPLAYED only. A failure category is present only on FAILED.
 * Audit attributes are an immutable allowlist snapshot, empty by default and before authorization.
 * Returning from the gateway does not confirm a transaction commit.
 */
public record CommandObservation(Stage stage, Class<?> commandType, CommandId attemptId, UUID correlationId,
                                 CommandId executionId, Failure failure, Map<String, String> auditAttributes) {

    public CommandObservation {
        auditAttributes = Map.copyOf(auditAttributes);
    }

    @Override
    public String toString() {
        return "CommandObservation[stage=" + stage + ", commandType=" + commandType + ", attemptId=" + attemptId
                + ", correlationId=" + correlationId + ", executionId=" + executionId + ", failure=" + failure + "]";
    }

    public enum Stage {
        SUBMITTED, DISPATCHING, RETURNED, REPLAYED, FAILED
    }

    public enum Failure {
        VALIDATION, MISSING_HANDLER, AUTHORIZATION, CONFLICT, BUSINESS, INFRASTRUCTURE
    }
}
