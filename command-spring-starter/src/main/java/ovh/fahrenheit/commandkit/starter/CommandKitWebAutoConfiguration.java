package ovh.fahrenheit.commandkit.starter;

import tools.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.DispatcherServlet;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandController;
import ovh.fahrenheit.commandkit.spring.CommandValidationCodeMapper;
import ovh.fahrenheit.commandkit.spring.CommandDecoder;
import ovh.fahrenheit.commandkit.spring.CommandHttpAdvice;
import ovh.fahrenheit.commandkit.spring.openapi.CommandOpenApiController;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;

/** Exposes the endpoint only when the host installs the web module and enables HTTP. */
@AutoConfiguration(after = CommandKitAutoConfiguration.class)
@ConditionalOnClass({CommandController.class, DispatcherServlet.class, ObjectMapper.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(CommandKitAutoConfiguration.class)
@ConditionalOnProperty(prefix = "commandkit.web", name = "enabled", havingValue = "true")
public class CommandKitWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    CommandHttpAdvice commandHttpAdvice(CommandKitProperties properties, ObjectMapper mapper,
                                        @Nullable CommandValidationCodeMapper codes) {
        return new CommandHttpAdvice(properties.web().validationDetails(), mapper, codes);
    }

    @Bean
    @ConditionalOnMissingBean
    CommandController commandController(CommandDecoder decoder, CommandGateway gateway) {
        return new CommandController(decoder, gateway);
    }

    @Bean
    @ConditionalOnMissingBean
    CommandDecoder commandDecoder(ObjectMapper mapper, CommandTypeRegistry registry,
                                  @Nullable CommandFingerprinter fingerprinter) {
        return new CommandDecoder(mapper, registry, fingerprinter);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(CommandOpenApiController.class)
    @ConditionalOnProperty(prefix = "commandkit.web.openapi", name = "enabled", havingValue = "true")
    static class OpenApiConfiguration {

        @Bean
        @ConditionalOnMissingBean
        CommandOpenApiController commandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry,
                                                          CommandGateway gateway, CommandKitProperties properties) {
            return new CommandOpenApiController(mapper, registry, gateway, properties.web().path(),
                    properties.web().validationDetails());
        }
    }
}
