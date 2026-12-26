package ovh.fahrenheit.commandkit.example.postgresql;

import org.jooq.DSLContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** A PostgreSQL store sharing the application's Spring JDBC transaction at READ COMMITTED. */
public final class PostgresExecutionStore implements ScopedCommandExecutionStore {

    private final ExecutionRepository executions;

    private final TransactionTemplate transactions;

    private final Map<Class<?>, ResultFormat<?>> formats;

    /** Use the same Spring transaction manager and jOOQ context as the business handlers. */
    public PostgresExecutionStore(DSLContext sql, PlatformTransactionManager manager, ResultFormat<?>... formats) {
        executions = new ExecutionRepository(sql);
        transactions = new TransactionTemplate(manager);

        var registered = new HashMap<Class<?>, ResultFormat<?>>();
        for (var format : formats) {
            if (registered.put(format.command(), format) != null) {
                throw new IllegalArgumentException("Duplicate command result format");
            }
        }

        this.formats = Map.copyOf(registered);
    }

    @Override
    public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> request,
                                                 CommandReceipt candidate, Supplier<R> handler) {
        var components = scope.components().toArray(String[]::new);
        for (var component : components) {
            requireUnicode(component);
        }
        requireUnicode(request.type());

        // Registration binds the exact command class to its declared result type.
        @SuppressWarnings("unchecked")
        var format = (ResultFormat<R>) formats.get(request.command().getClass());
        if (format == null) {
            throw new IllegalArgumentException("No result format registered for this command");
        }

        var key = request.idempotencyKey().value();

        return transactions.execute(status -> {
            if (!executions.reserve(components, request, candidate, format)) {
                var stored = executions.lock(components, key);

                return ExecutionMapper.replay(stored, request, format);
            }

            var result = handler.get();
            executions.complete(components, key, ExecutionMapper.encode(result, format));

            return new CommandExecution<>(candidate, result);
        });
    }

    /** Delete at most limit completed entries older than cutoff. Locked entries are skipped. */
    public int deleteCompletedBefore(Instant cutoff, int limit) {
        return executions.deleteCompletedBefore(cutoff, limit);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static void requireUnicode(String value) {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException("Malformed command identifier");
        }
    }
}
