# Plain Java

Use the classpath. The Spring adapters share packages and cannot be loaded
together as JPMS modules. Use `CommandBus.builder()` for explicit registration.
Types in `.internal` packages can change without notice, even when Java
requires public visibility. See [ADR 0019](https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0019-java-api-boundaries.md).

Use the `Greet` record from the [quick start](./quickstart#plain-java). In a main method, register one handler per concrete command class and build an immutable bus.

```java
record Print(String message) implements Command<Void> {
}

var bus = CommandBus.builder()
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .registerVoid(Print.class, command -> System.out.println(command.message()))
        .validator(Greet.class, command -> {
            if (command.name() == null || command.name().isBlank()) {
                throw new CommandValidationException("Name is required");
            }
        })
        .build();

String greeting = bus.dispatch(new Greet("Ada"));
bus.dispatch(new Print(greeting));
```

Duplicate handlers fail at registration. Each build snapshots the registrations. Add `.interceptor(instance)` or `.metadataProvider(provider)` before building. Validators match the exact command class.
