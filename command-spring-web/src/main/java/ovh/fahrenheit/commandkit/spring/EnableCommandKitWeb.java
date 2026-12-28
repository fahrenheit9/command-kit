package ovh.fahrenheit.commandkit.spring;

import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Enables the bus and the command endpoint in a Spring MVC application. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnableCommandKit
@Import({CommandDecoder.class, CommandController.class, CommandHttpAdvice.class, CommandGatewayConfiguration.class})
public @interface EnableCommandKitWeb {
}
