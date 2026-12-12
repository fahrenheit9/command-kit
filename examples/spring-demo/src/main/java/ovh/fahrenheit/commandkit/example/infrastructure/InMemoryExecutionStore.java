package ovh.fahrenheit.commandkit.example.infrastructure;

import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Single-process demonstration only. Entries disappear when the application stops.
 * Production adapters must atomically commit the receipt and business writes in a database.
 */
public final class InMemoryExecutionStore implements CommandExecutionStore {

    private final Map<IdempotencyKey, Entry<?>> entries = new HashMap<>();

    @Override
    public synchronized <R> CommandExecution<R> execute(
            CommandSubmission<R> submission,
            CommandReceipt candidate,
            Supplier<R> handler) {
        var previous = entries.get(submission.idempotencyKey());

        if (previous != null) {
            if (previous.submission().command().getClass() != submission.command().getClass()
                    || !previous.submission().type().equals(submission.type())
                    || !previous.submission().payload().equals(submission.payload())) {
                throw new IdempotencyConflictException();
            }

            // The identical command class fixes the result type for this entry.
            @SuppressWarnings("unchecked")
            var stored = (CommandExecution<R>) previous.execution();

            return stored.asReplay();
        }

        var execution = new CommandExecution<>(candidate, handler.get());

        entries.put(submission.idempotencyKey(), new Entry<>(submission, execution));

        return execution;
    }

    private record Entry<R>(CommandSubmission<R> submission, CommandExecution<R> execution) {
    }
}
