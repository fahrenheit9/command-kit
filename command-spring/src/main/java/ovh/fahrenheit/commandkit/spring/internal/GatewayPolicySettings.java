package ovh.fahrenheit.commandkit.spring.internal;

import org.springframework.core.env.Environment;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;

import java.util.Locale;

/** Optional typed starter settings. A missing policy leaves the choice to the gateway. */
public interface GatewayPolicySettings {

    IdempotencyPolicy policy();

    static GatewayPolicySettings from(Environment environment) {
        var value = environment.getProperty("commandkit.idempotency.policy");

        return () -> value == null ? null : parse(value);
    }

    static IdempotencyPolicy parse(String policy) {
        try {
            return IdempotencyPolicy.valueOf(policy.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "commandkit.idempotency.policy must be disabled, optional or required");
        }
    }
}
