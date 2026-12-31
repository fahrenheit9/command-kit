package ovh.fahrenheit.commandkit.core;

/** Resolves a non-global retry namespace from trusted host data before store access. */
@FunctionalInterface
public interface IdempotencyScopeResolver {

    /** Return a non-null, non-global scope. The gateway rejects null before store access. */
    IdempotencyScope resolve();
}
