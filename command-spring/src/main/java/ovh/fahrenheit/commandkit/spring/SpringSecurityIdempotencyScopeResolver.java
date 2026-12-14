package ovh.fahrenheit.commandkit.spring;

import org.springframework.security.core.Authentication;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.IdempotencyScopeResolver;

import java.util.Objects;
import java.util.function.Function;

/** Opt-in isolation for keyed requests using trusted Spring Security identity. */
public final class SpringSecurityIdempotencyScopeResolver implements IdempotencyScopeResolver {

    private final Function<Authentication, IdempotencyScope> mapping;

    private SpringSecurityIdempotencyScopeResolver(Function<Authentication, IdempotencyScope> mapping) {
        this.mapping = Objects.requireNonNull(mapping);
    }

    public static SpringSecurityIdempotencyScopeResolver byPrincipal() {
        return by(authentication -> IdempotencyScope.of("principal", authentication.getName()));
    }

    public static SpringSecurityIdempotencyScopeResolver by(Function<Authentication, IdempotencyScope> mapping) {
        return new SpringSecurityIdempotencyScopeResolver(mapping);
    }

    @Override
    public IdempotencyScope resolve() {
        return mapping.apply(SpringCommandSecurity.currentAuthentication());
    }
}
