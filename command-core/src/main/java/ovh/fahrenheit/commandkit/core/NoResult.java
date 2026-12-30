package ovh.fahrenheit.commandkit.core;

/**
 * Marks a successful command with no application result.
 *
 * @deprecated Since 0.7.0, scheduled for removal in 0.8.0. Use {@code Command<Void>}
 * with a void Spring handler or {@link CommandBusBuilder#registerVoid}.
 */
@Deprecated(since = "0.7.0", forRemoval = true)
public enum NoResult {
    INSTANCE
}
