package ovh.fahrenheit.commandkit.spring;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Requires authentication and a true Spring Security expression before dispatch or replay.
 * Declare directly alongside @CommandHandler on the concrete service method.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommandAuthorize {

    String value();
}
