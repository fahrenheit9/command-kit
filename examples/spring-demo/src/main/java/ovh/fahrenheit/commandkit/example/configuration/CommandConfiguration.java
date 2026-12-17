package ovh.fahrenheit.commandkit.example.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;
import ovh.fahrenheit.commandkit.example.infrastructure.ExampleCommandInterceptor;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryExecutionStore;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryUserRepository;
import ovh.fahrenheit.commandkit.example.user.RegisterUserValidator;
import ovh.fahrenheit.commandkit.example.user.UserApplicationService;
import ovh.fahrenheit.commandkit.example.user.UserRepository;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.DeleteUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RenameUserCommand;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;

import javax.crypto.KeyGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
class CommandConfiguration {

    @Bean
    ExampleCommandInterceptor exampleCommandInterceptor() {
        return new ExampleCommandInterceptor();
    }

    @Bean
    UserRepository users() {
        return new InMemoryUserRepository();
    }

    @Bean
    RegisterUserValidator registerUserValidator(UserRepository users) {
        return new RegisterUserValidator(users);
    }

    @Bean
    UserApplicationService userService(UserRepository users) {
        return new UserApplicationService(users);
    }

    @Bean
    CommandFingerprinter commandFingerprinter() throws NoSuchAlgorithmException {
        // This demo discards its store and key together on shutdown.
        var generator = KeyGenerator.getInstance("HmacSHA256");
        generator.init(256);

        return CommandFingerprinter.hmacSha256("demo", generator.generateKey());
    }

    @Bean
    ScopedCommandExecutionStore executions() {
        return new InMemoryExecutionStore();
    }

    static Map<String, Class<? extends Command<?>>> httpCommands() {
        return Map.ofEntries(
                Map.entry("RegisterUser", RegisterUserCommand.class),
                Map.entry("CreateUser", CreateUserCommand.class),
                Map.entry("RenameUser", RenameUserCommand.class),
                Map.entry("DeleteUser", DeleteUserCommand.class));
    }

    @Bean
    CommandTypeRegistry commandTypes() {
        return new CommandTypeRegistry(httpCommands());
    }
}
