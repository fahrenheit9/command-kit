package ovh.fahrenheit.commandkit.starter;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationPropertiesBinding;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.spring.CommandAuthorize;
import ovh.fahrenheit.commandkit.spring.CommandGatewayConfiguration;
import ovh.fahrenheit.commandkit.spring.CommandHandlerScanner;
import ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor;
import ovh.fahrenheit.commandkit.spring.CommandTelemetry;
import ovh.fahrenheit.commandkit.spring.internal.CommandMethods;
import ovh.fahrenheit.commandkit.spring.internal.CommandSecuritySettings;
import ovh.fahrenheit.commandkit.spring.internal.GatewayPolicySettings;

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
    @ConditionalOnMissingBean(CommandHandlerScanner.class)
    static BeanPostProcessor rejectUnenforcedCommandRules(Environment environment) {
        if (CommandSecuritySettings.requiresAuthentication(environment)) {
            throw new BeanCreationException(CommandSecuritySettings.REQUIRE_AUTHENTICATION
                    + " requires the Command Kit scanner");
        }

        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                var target = AopProxyUtils.ultimateTargetClass(bean);
                var methods = CommandMethods.declaredHandlers(target, beanName);

                if (methods.stream().anyMatch(method -> method.isAnnotationPresent(CommandAuthorize.class))) {
                    throw new BeanCreationException(beanName, "@CommandAuthorize requires the Command Kit scanner");
                }

                return bean;
            }
        };
    }

    @Bean
    @ConditionalOnProperty(prefix = "commandkit.logging", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean
    CommandLoggingInterceptor commandLoggingInterceptor() {
        return new CommandLoggingInterceptor();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ObservationRegistry.class)
    @ConditionalOnProperty(prefix = "commandkit.observation", name = "enabled", havingValue = "true")
    static class Observations {

        @Bean
        @ConditionalOnMissingBean
        CommandTelemetry commandTelemetry(ObservationRegistry registry) {
            return new CommandTelemetry(registry);
        }
    }

    @ConditionalOnMissingBean(CommandGateway.class)
    @Import(CommandGatewayConfiguration.class)
    @EnableConfigurationProperties(IdempotencyProperties.class)
    static class DefaultGateway {

        @Bean
        @ConfigurationPropertiesBinding
        static Converter<String, IdempotencyPolicy> idempotencyPolicyConverter() {
            return GatewayPolicySettings::parse;
        }
    }

    /** @param policy defaults to optional with a store or disabled without one */
    @ConfigurationProperties("commandkit.idempotency")
    record IdempotencyProperties(IdempotencyPolicy policy) implements GatewayPolicySettings {
    }
}
