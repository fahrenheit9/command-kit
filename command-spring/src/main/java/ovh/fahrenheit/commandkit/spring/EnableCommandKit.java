package ovh.fahrenheit.commandkit.spring;

import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Enables handler discovery and the command bus without an HTTP endpoint. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(CommandHandlerScanner.class)
public @interface EnableCommandKit {
}
