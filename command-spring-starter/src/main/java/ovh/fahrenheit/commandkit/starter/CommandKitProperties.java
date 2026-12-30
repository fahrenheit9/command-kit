package ovh.fahrenheit.commandkit.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param enabled enable Command Kit auto-configuration
 * @param logging execution logging settings
 * @param observation optional Micrometer instrumentation
 * @param security handler authorization defaults
 * @param web optional MVC endpoint settings
 */
@ConfigurationProperties("commandkit")
record CommandKitProperties(@DefaultValue("true") boolean enabled,
                            @DefaultValue Logging logging,
                            @DefaultValue Observation observation,
                            @DefaultValue Security security,
                            @DefaultValue Web web) {

    /** @param requireAuthentication require a signed-in caller for handlers without an explicit rule */
    record Security(@DefaultValue("false") boolean requireAuthentication) {
    }

    /** @param enabled observe gateway submissions and bus executions */
    record Observation(@DefaultValue("false") boolean enabled) {
    }

    /** @param enabled publish the standalone command OpenAPI document */
    record OpenApi(@DefaultValue("false") boolean enabled) {
    }

    /** @param enabled log execution outcomes on the default bus */
    record Logging(@DefaultValue("false") boolean enabled) {
    }

    /**
     * @param enabled expose the Spring MVC command endpoint when command-spring-web is installed
     * @param path POST endpoint for synchronous command execution
     * @param checkHandlers warn about exposed commands missing from a local handler scanner
     * @param validationDetails expose public validation fields and approved business codes on HTTP 400
     * @param openapi optional OpenAPI document settings
     */
    record Web(@DefaultValue("false") boolean enabled,
               @DefaultValue("/commands") String path,
               @DefaultValue("true") boolean checkHandlers,
               @DefaultValue("false") boolean validationDetails,
               @DefaultValue OpenApi openapi) {

        Web {
            if (enabled && !path.startsWith("/")) {
                throw new IllegalArgumentException("commandkit.web.path must start with /");
            }
        }
    }
}
