package ovh.fahrenheit.writ.spring.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.util.LinkedHashMap;
import java.util.List;

/** Install the 0.8 aliases before Boot evaluates property conditions or MVC resolves paths. */
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class LegacySettings implements Condition {

    private static final Logger LOG = LoggerFactory.getLogger(LegacySettings.class);

    private static final String SOURCE = "writLegacySettings";

    private static final List<String> KEYS = List.of(
            "enabled", "logging.enabled", "observation.enabled", "security.require-authentication",
            "idempotency.policy", "web.enabled", "web.path", "web.check-handlers",
            "web.validation-details", "web.openapi.enabled");

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        if (context.getEnvironment() instanceof ConfigurableEnvironment environment
                && !environment.getPropertySources().contains(SOURCE)) {
            var aliases = new LinkedHashMap<String, Object>();
            for (var key : KEYS) {
                var current = "writ." + key;
                var legacy = "commandkit." + key;
                if (!environment.containsProperty(current) && environment.containsProperty(legacy)) {
                    aliases.put(current, environment.getProperty(legacy));
                    LOG.warn("Property {} is deprecated. Use {} before upgrading past Writ 0.8", legacy, current);
                }
            }

            environment.getPropertySources().addLast(new MapPropertySource(SOURCE, aliases));
        }

        return true;
    }
}
