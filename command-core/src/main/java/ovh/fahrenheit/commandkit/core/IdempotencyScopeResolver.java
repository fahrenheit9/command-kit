package ovh.fahrenheit.commandkit.core;

/** Resolves a non-global retry namespace from trusted host data before store access. */
@FunctionalInterface
public interface IdempotencyScopeResolver {

    /** Resolve a non-global scope from trusted host data or throw before lookup. */
    IdempotencyScope resolve();
}
