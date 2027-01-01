package ovh.fahrenheit.writ.starter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.spring.web.CommandController;
import ovh.fahrenheit.writ.spring.web.CommandDecoder;

import static org.assertj.core.api.Assertions.assertThat;

class WritWebAutoConfigurationTest {

    @Test
    void mvcAndJacksonAloneDoNotActivateTheCommandEndpoint() {
        // Arrange
        var context = new WebApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader(CommandController.class, CommandDecoder.class))
                .withConfiguration(AutoConfigurations.of(
                        WritAutoConfiguration.class, WritWebAutoConfiguration.class))
                .withPropertyValues("writ.web.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasNotFailed()
                    .hasSingleBean(CommandBus.class)
                    .hasSingleBean(CommandGateway.class)
                    .doesNotHaveBean(WritWebAutoConfiguration.class)
                    .doesNotHaveBean(CommandController.class)
                    .doesNotHaveBean(CommandDecoder.class);
        });
    }

    @Test
    void webConfigurationRequiresTheLocalAutoConfiguration() {
        // Arrange
        var context = new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WritWebAutoConfiguration.class))
                .withPropertyValues("writ.web.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasNotFailed()
                    .doesNotHaveBean(CommandDecoder.class)
                    .doesNotHaveBean(CommandController.class);
        });
    }
}
