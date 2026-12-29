# Run your first command

<!-- dev -->
This guide follows the development branch (`__SNAPSHOT__`). The quick start works with the stable Maven Central release (`__STABLE__`). For newer features, [install a development snapshot](./installation#snapshots).

<!-- end -->
<!-- release -->
This guide uses Command Kit __STABLE__ from Maven Central.
<!-- end -->

## Spring Boot

Starting from scratch? Choose [Maven or Gradle](./installation#start-from-an-empty-directory).

In a Spring Boot 4.2 Maven project with Java 21+, add [command-spring-starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__) to your dependencies. [Using plain Java?](#plain-java)

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__STABLE__</version>
</dependency>
```

Save the [local example](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-bus) as
`src/main/java/ovh/fahrenheit/commandkit/local/LocalBusDemo.java`. Spring discovers the service at startup.
The starter registers its handler and supplies the bus. No web server or database is required.

<<< ../../examples/spring-bus/src/main/java/ovh/fahrenheit/commandkit/local/LocalBusDemo.java

Run the main class in your IDE or use one of the following commands. Look for **Hello, Ada!** in the output.

```bash
mvn compile exec:java -Dexec.mainClass=ovh.fahrenheit.commandkit.local.LocalBusDemo
gradle run
```

In an existing application, inject `CommandBus` into your caller and dispatch after startup.
See [handler initialization](./spring#handler-initialization) if you use lazy loading.

### Validate input and request a receipt

The starter checks `@NotBlank` before invoking the handler. For local calls
that need a receipt, the same starter supplies a `CommandGateway` automatically.
The two-argument submission below omits the retry key. It works without a
store or an HTTP endpoint. Direct dispatch returns a `String`, while the
gateway returns the result together with its execution metadata.

Save `GatewayCheck.java` next to `LocalBusDemo.java` in the same project.

```java
package ovh.fahrenheit.commandkit.local;

import jakarta.validation.ConstraintViolationException;
import org.springframework.boot.SpringApplication;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.local.LocalBusDemo.Greet;

public class GatewayCheck {

    public static void main(String[] args) {
        try (var context = SpringApplication.run(LocalBusDemo.class, args)) {
            var bus = context.getBean(CommandBus.class);
            try {
                bus.dispatch(new Greet(" "));
                throw new AssertionError("Expected validation to reject a blank name");
            } catch (ConstraintViolationException expected) {
                System.out.println("Blank name rejected");
            }

            var gateway = context.getBean(CommandGateway.class);
            var execution = gateway.execute(new CommandSubmission<>(new Greet("Ada"), "greet"));
            String greeting = execution.result();
            System.out.println(greeting);
            System.out.println("Command ID: " + execution.receipt().commandId().value());
        }
    }
}
```

Run either command. Expect a rejection, a greeting and a new command ID.

```bash
mvn compile exec:java -Dexec.mainClass=ovh.fahrenheit.commandkit.local.GatewayCheck
gradle run -Pentry=ovh.fahrenheit.commandkit.local.GatewayCheck
```

To support retries, supply a [transactional store](./postgresql), select a
[key policy](./idempotency#policy) and submit a key with a fingerprint.
Adding a store leaves direct bus calls unchanged.

## Plain Java

In a Java 21+ Maven project, add [command-core](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core/__STABLE__) to the dependencies in `pom.xml`. Maven downloads the library from Central using its default configuration.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-core</artifactId>
    <version>__STABLE__</version>
</dependency>
```

Save this class as `src/main/java/Hello.java`. The command declares its result type, and the bus routes it to the registered function.

```java
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;

public class Hello {

    record Greet(String name) implements Command<String> {
    }

    public static void main(String[] args) {
        var bus = CommandBus.builder()
                .register(Greet.class, command -> "Hello, " + command.name() + "!")
                .build();

        String greeting = bus.dispatch(new Greet("Ada"));
        System.out.println(greeting);
    }
}
```

Run `Hello.main` in your IDE or execute one of the following commands from your project root. Expect **Hello, Ada!**

```bash
mvn compile exec:java -Dexec.mainClass=Hello
gradle run -Pentry=Hello
```

See the [release documentation](https://github.com/fahrenheit9/command-kit/tree/v__STABLE__) for the released API and examples.

[Compare integration options](./installation) or [run the examples](./examples).
