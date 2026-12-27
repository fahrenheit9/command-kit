package ovh.fahrenheit.commandkit.example.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryExecutionStore;
import ovh.fahrenheit.commandkit.example.infrastructure.InMemoryUserRepository;
import ovh.fahrenheit.commandkit.example.user.UserRepository;

import javax.crypto.KeyGenerator;
import java.security.NoSuchAlgorithmException;

@Configuration(proxyBeanMethods = false)
class InMemoryConfiguration {

    @Bean
    UserRepository users() {
        return new InMemoryUserRepository();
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
}
