package ovh.fahrenheit.writ.spring;

import ovh.fahrenheit.writ.spring.internal.LegacySettings;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Enables handler discovery and the command bus without an HTTP endpoint. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(LegacySettings.class)
@Import(CommandHandlerScanner.class)
public @interface EnableWrit {
}
