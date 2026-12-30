package ovh.fahrenheit.commandkit.spring.internal;

import org.springframework.core.env.Environment;

/** Read the same strict setting during early scanner registration in Spring and Boot. */
public final class CommandSecuritySettings {

    public static final String REQUIRE_AUTHENTICATION = "commandkit.security.require-authentication";

    private CommandSecuritySettings() {
    }

    public static boolean requiresAuthentication(Environment environment) {
        var value = environment.getProperty(REQUIRE_AUTHENTICATION, "false").strip();
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }

        if ("false".equalsIgnoreCase(value)) {
            return false;
        }

        throw new IllegalArgumentException(REQUIRE_AUTHENTICATION + " must be true or false");
    }
}
