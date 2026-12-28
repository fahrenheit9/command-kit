package ovh.fahrenheit.commandkit.example.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import ovh.fahrenheit.commandkit.example.infrastructure.ExampleCommandInterceptor;
import ovh.fahrenheit.commandkit.example.user.RegisterUserValidator;
import ovh.fahrenheit.commandkit.example.user.UserApplicationService;
import ovh.fahrenheit.commandkit.example.user.UserRepository;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.DeleteUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RenameUserCommand;
import ovh.fahrenheit.commandkit.example.web.CommandErrorAdvice;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;

@Configuration(proxyBeanMethods = false)
@ComponentScan(basePackageClasses = CommandErrorAdvice.class)
public class CommandConfiguration {

    @Bean
    ExampleCommandInterceptor exampleCommandInterceptor() {
        return new ExampleCommandInterceptor();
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
    CommandTypeRegistry commandTypes() {
        return CommandTypeRegistry.builder()
                .register("RegisterUser", RegisterUserCommand.class)
                .register("CreateUser", CreateUserCommand.class, "CreateUser.v1")
                .register("RenameUser", RenameUserCommand.class)
                .register("DeleteUser", DeleteUserCommand.class)
                .build();
    }
}
