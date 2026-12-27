# Run your first command

This guide follows the development branch (`__SNAPSHOT__`). The quick start works with the stable Maven Central release (`__STABLE__`). For newer features, [install a development snapshot](./installation#snapshots).

## Add the dependency

In a Java 21+ Maven project, add [command-core](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core/__STABLE__) to the dependencies in `pom.xml`. Maven downloads the library from Central using its default configuration.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-core</artifactId>
    <version>__STABLE__</version>
</dependency>
```

## Write the application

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

Run `Hello.main` in your IDE or execute the following command from your project root. Expect **Hello, Ada!**

```bash
mvn compile exec:java -Dexec.mainClass=Hello
```

## Using Spring Boot 4.2?

Change the artifact ID to [command-spring-starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__) and keep the same version. Register the [greeting service](./spring), inject `CommandBus` and call `bus.dispatch(new Greet("Ada"))`. See the [release documentation](https://github.com/fahrenheit9/command-kit/tree/v__STABLE__) for the released API and examples.

[Compare integration options](./installation) or [run the examples](./examples).
