package ovh.fahrenheit.commandkit.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandGatewayConfiguration;
import ovh.fahrenheit.commandkit.spring.CommandHandlerScanner;
import ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor;

/** Enables a local bus by default. Storage and execution logging are opt-in. */
@AutoConfiguration
@EnableConfigurationProperties(CommandKitProperties.class)
@ConditionalOnProperty(prefix = "commandkit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CommandKitAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(CommandBus.class)
    static CommandHandlerScanner commandHandlerScanner() {
        return new CommandHandlerScanner();
    }

    @Bean
    @ConditionalOnProperty(prefix = "commandkit.logging", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean
    CommandLoggingInterceptor commandLoggingInterceptor() {
        return new CommandLoggingInterceptor();
    }

    @ConditionalOnMissingBean(CommandGateway.class)
    @Import(CommandGatewayConfiguration.class)
    static class DefaultGateway {
    }
}
