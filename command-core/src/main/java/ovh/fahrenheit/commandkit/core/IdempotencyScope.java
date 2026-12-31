package ovh.fahrenheit.commandkit.core;

import java.util.Arrays;
import java.util.List;

/**
 * An ordered, case-sensitive namespace for client retry keys. Components remain
 * separate so embedded delimiters cannot make two different scopes equal.
 * The empty list is reserved for legacy global storage.
 *
 * @param components non-null list of non-null scope components
 */
public record IdempotencyScope(List<String> components) {

    public static final IdempotencyScope GLOBAL = new IdempotencyScope(List.of());

    public IdempotencyScope {
        for (var component : components) {
            if (component == null || component.isBlank() || component.chars().anyMatch(Character::isISOControl)) {
                throw new IdempotencyPolicyException("A valid idempotency scope is required");
            }
        }

        components = List.copyOf(components);
    }

    public static IdempotencyScope of(String... components) {
        return new IdempotencyScope(Arrays.asList(components));
    }

    @Override
    public String toString() {
        return "IdempotencyScope[redacted]";
    }
}
