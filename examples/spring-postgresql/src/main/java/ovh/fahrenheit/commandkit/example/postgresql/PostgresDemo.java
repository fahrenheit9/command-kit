package ovh.fahrenheit.commandkit.example.postgresql;

import org.jooq.DSLContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.example.configuration.CommandConfiguration;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.UserRepository;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.DeleteUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RenameUserCommand;

import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;

@SpringBootApplication
@Import(CommandConfiguration.class)
public class PostgresDemo {

    public static void main(String[] args) {
        SpringApplication.run(PostgresDemo.class, args);
    }

    @Bean
    UserRepository users(DSLContext sql) {
        return new JooqUserRepository(sql);
    }

    @Bean
    CommandFingerprinter commandFingerprinter(@Value("${demo.hmac-key}") String encodedKey) {
        var key = Base64.getDecoder().decode(encodedKey);
        if (key.length < 32) {
            throw new IllegalArgumentException("The demo HMAC key requires at least 32 bytes");
        }

        return CommandFingerprinter.hmacSha256("demo", new SecretKeySpec(key, "HmacSHA256"));
    }

    @Bean
    PostgresExecutionStore commandStore(DSLContext sql, PlatformTransactionManager manager) {
        return new PostgresExecutionStore(sql, manager,
                userIdFormat(CreateUserCommand.class),
                userIdFormat(RegisterUserCommand.class),
                voidFormat(RenameUserCommand.class),
                voidFormat(DeleteUserCommand.class));
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static ResultFormat<UserId> userIdFormat(Class<? extends Command<UserId>> command) {
        return new ResultFormat<>(command, "user-id", 1,
                id -> id.value().toString().getBytes(UTF_8),
                bytes -> new UserId(UUID.fromString(new String(bytes, UTF_8))));
    }

    private static ResultFormat<Void> voidFormat(Class<? extends Command<Void>> command) {
        return new ResultFormat<>(command, "void", 1, ignored -> null, bytes -> null);
    }
}
