package ovh.fahrenheit.commandkit.starter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandController;
import ovh.fahrenheit.commandkit.spring.CommandDecoder;

import static org.assertj.core.api.Assertions.assertThat;

class CommandKitWebAutoConfigurationTest {

    @Test
    void mvcAndJacksonAloneDoNotActivateTheCommandEndpoint() {
        // Arrange
        var context = new WebApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader(CommandController.class, CommandDecoder.class))
                .withConfiguration(AutoConfigurations.of(
                        CommandKitAutoConfiguration.class, CommandKitWebAutoConfiguration.class))
                .withPropertyValues("commandkit.web.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasNotFailed()
                    .hasSingleBean(CommandBus.class)
                    .hasSingleBean(CommandGateway.class)
                    .doesNotHaveBean(CommandKitWebAutoConfiguration.class)
                    .doesNotHaveBean(CommandController.class)
                    .doesNotHaveBean(CommandDecoder.class);
        });
    }

    @Test
    void webConfigurationRequiresTheLocalAutoConfiguration() {
        // Arrange
        var context = new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(CommandKitWebAutoConfiguration.class))
                .withPropertyValues("commandkit.web.enabled=true");

        // Act
        context.run(application -> {
            // Assert
            assertThat(application).hasNotFailed()
                    .doesNotHaveBean(CommandDecoder.class)
                    .doesNotHaveBean(CommandController.class);
        });
    }
}
