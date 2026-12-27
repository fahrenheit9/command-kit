package ovh.fahrenheit.commandkit.core;

/**
 * Observes a gateway attempt on the caller's thread. Implementations must be thread-safe.
 * Runtime exceptions are isolated per observer. Keep transactional writes in the host store.
 */
@FunctionalInterface
public interface CommandObserver {

    void observe(CommandObservation event);
}
