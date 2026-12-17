package ovh.fahrenheit.commandkit.example.infrastructure;

import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandFingerprint;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Single-process demonstration only. Entries disappear when the application stops.
 * Production adapters must atomically commit the receipt and business writes in a database.
 */
public final class InMemoryExecutionStore implements ScopedCommandExecutionStore {

    private final Map<ScopedIdempotencyKey, Entry<?>> entries = new HashMap<>();

    private final Set<ScopedIdempotencyKey> inProgress = new HashSet<>();

    @Override
    public synchronized <R> CommandExecution<R> executeScoped(
            IdempotencyScope scope,
            CommandSubmission<R> submission,
            CommandReceipt candidate,
            Supplier<R> handler) {
        var key = new ScopedIdempotencyKey(scope, submission.idempotencyKey());
        var previous = entries.get(key);

        if (previous != null) {
            if (previous.commandClass() != submission.command().getClass()
                    || !previous.execution().receipt().type().equals(submission.type())
                    || !previous.fingerprint().equals(submission.fingerprint())) {
                throw new IdempotencyConflictException();
            }

            // The identical command class fixes the result type for this entry.
            @SuppressWarnings("unchecked")
            var stored = (CommandExecution<R>) previous.execution();

            return stored.asReplay();
        }

        // The monitor is reentrant, so a nested submission can still reach this point.
        if (!inProgress.add(key)) {
            throw new IllegalStateException("Execution for this idempotency key is already in progress");
        }

        try {
            var execution = new CommandExecution<>(candidate, handler.get());

            entries.put(key, new Entry<>(submission.command().getClass(), submission.fingerprint(), execution));

            return execution;
        } finally {
            inProgress.remove(key);
        }
    }

    private record ScopedIdempotencyKey(IdempotencyScope scope, IdempotencyKey key) {
    }

    private record Entry<R>(Class<?> commandClass, CommandFingerprint fingerprint, CommandExecution<R> execution) {
    }
}
