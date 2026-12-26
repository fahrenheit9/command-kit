package ovh.fahrenheit.commandkit.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import ovh.fahrenheit.commandkit.example.configuration.CommandConfiguration;

@SpringBootApplication(scanBasePackageClasses = CommandConfiguration.class)
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}
