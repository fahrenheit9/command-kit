package ovh.fahrenheit.commandkit.core;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Identifies a public application-service method as the handler for a business command.
 *
 * <p>The method must be an instance method accepting exactly one parameter of the
 * declared command type and returning the configured business exact result type.
 * Framework integration is responsible for discovery and invocation.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommandHandler {
    Class<? extends Command<?>> value();
}
