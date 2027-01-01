package ovh.fahrenheit.writ.starter;

import tools.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import ovh.fahrenheit.writ.spring.internal.LegacySettings;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.DispatcherServlet;
import ovh.fahrenheit.writ.core.CommandFingerprinter;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.spring.web.CommandController;
import ovh.fahrenheit.writ.spring.web.CommandValidationCodeMapper;
import ovh.fahrenheit.writ.spring.web.CommandDecoder;
import ovh.fahrenheit.writ.spring.web.CommandHttpAdvice;
import ovh.fahrenheit.writ.spring.openapi.CommandOpenApiController;
import ovh.fahrenheit.writ.spring.web.CommandTypeRegistry;

/** Exposes the endpoint only when the host installs the web module and enables HTTP. */
@Conditional(LegacySettings.class)
@AutoConfiguration(after = WritAutoConfiguration.class)
@ConditionalOnClass({CommandController.class, DispatcherServlet.class, ObjectMapper.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(WritAutoConfiguration.class)
@ConditionalOnProperty(prefix = "writ.web", name = "enabled", havingValue = "true")
public class WritWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    CommandHttpAdvice commandHttpAdvice(WritProperties properties, ObjectMapper mapper,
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
    @ConditionalOnProperty(prefix = "writ.web.openapi", name = "enabled", havingValue = "true")
    static class OpenApiConfiguration {

        @Bean
        @ConditionalOnMissingBean
        CommandOpenApiController commandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry,
                                                          CommandGateway gateway, WritProperties properties) {
            return new CommandOpenApiController(mapper, registry, gateway, properties.web().path(),
                    properties.web().validationDetails());
        }
    }
}
