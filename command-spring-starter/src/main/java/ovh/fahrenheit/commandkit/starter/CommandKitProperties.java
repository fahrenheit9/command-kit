package ovh.fahrenheit.commandkit.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param enabled enable Command Kit auto-configuration
 * @param logging execution logging settings
 * @param web optional MVC endpoint settings
 */
@ConfigurationProperties("commandkit")
record CommandKitProperties(@DefaultValue("true") boolean enabled,
                            @DefaultValue Logging logging,
                            @DefaultValue Web web) {

    /** @param enabled log execution outcomes on the default bus */
    record Logging(@DefaultValue("false") boolean enabled) {
    }

    /**
     * @param enabled expose the Spring MVC command endpoint when command-spring-web is installed
     * @param path POST endpoint for synchronous command execution
     */
    record Web(@DefaultValue("false") boolean enabled,
               @DefaultValue("/api/commands") String path) {

        Web {
            if (enabled && !path.startsWith("/")) {
                throw new IllegalArgumentException("commandkit.web.path must start with /");
            }
        }
    }
}
