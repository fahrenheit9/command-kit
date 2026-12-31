package ovh.fahrenheit.commandkit.core;

import java.util.Objects;

/**
 * An execution with a required receipt and a possibly null business result.
 * The replay flag describes this delivery and is independent of the stored receipt.
 *
 * <p>For {@code Command<Void>}, ignore the result. For other commands a null
 * result can be a valid business outcome. The HTTP adapter uses the declared
 * type to choose 204 for Void and the deprecated NoResult marker, or 200
 * for ordinary results, including JSON {@code null}.
 *
 * @param <R> the result declared by the command
 * @param receipt non-null server execution metadata
 * @param result original business result, possibly null
 * @param replayed whether the store served an existing execution
 * @see <a href="https://github.com/fahrenheit9/command-kit/blob/main/docs/guide/http.md#commands-without-results">HTTP result rules</a>
 */
public record CommandExecution<R>(CommandReceipt receipt, R result, boolean replayed) {

    public CommandExecution {
        Objects.requireNonNull(receipt, "Receipt is required");
    }

    public CommandExecution(CommandReceipt receipt, R result) {
        this(receipt, result, false);
    }

    /** Returns a replay with the same receipt and result, including a null result. */
    public CommandExecution<R> asReplay() {
        return new CommandExecution<>(receipt, result, true);
    }

    @Override
    public String toString() {
        return "CommandExecution[commandId=" + receipt.commandId().value() + ", replayed=" + replayed + "]";
    }
}
