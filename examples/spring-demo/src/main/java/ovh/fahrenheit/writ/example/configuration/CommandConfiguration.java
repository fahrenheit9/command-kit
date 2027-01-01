package ovh.fahrenheit.writ.example.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import ovh.fahrenheit.writ.example.infrastructure.ExampleCommandInterceptor;
import ovh.fahrenheit.writ.example.user.RegisterUserValidator;
import ovh.fahrenheit.writ.example.user.UserApplicationService;
import ovh.fahrenheit.writ.example.user.UserRepository;
import ovh.fahrenheit.writ.example.user.command.CreateUserCommand;
import ovh.fahrenheit.writ.example.user.command.DeleteUserCommand;
import ovh.fahrenheit.writ.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.writ.example.user.command.RenameUserCommand;
import ovh.fahrenheit.writ.example.web.CommandErrorAdvice;
import ovh.fahrenheit.writ.spring.web.CommandTypeRegistry;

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
