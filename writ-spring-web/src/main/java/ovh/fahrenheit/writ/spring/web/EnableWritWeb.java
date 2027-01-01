package ovh.fahrenheit.writ.spring.web;

import ovh.fahrenheit.writ.spring.CommandGatewayConfiguration;
import ovh.fahrenheit.writ.spring.EnableWrit;

import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Enables the bus and the command endpoint in a Spring MVC application. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnableWrit
@Import({CommandDecoder.class, CommandController.class, CommandHttpAdvice.class, CommandGatewayConfiguration.class})
public @interface EnableWritWeb {
}
