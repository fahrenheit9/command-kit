# Explicit Spring integration

Use `ovh.fahrenheit.commandkit:command-spring` for Spring Framework applications
or explicit configuration. Spring MVC and Jackson are optional. The
[Boot starter](../command-spring-starter/README.md) configures the same bus automatically.

## Local dispatch

```java
@Configuration(proxyBeanMethods = false)
@EnableCommandKit
class Commands {
}
```

Register your application services with Spring. Inject `CommandBus` to call
`bus.dispatch(command)` after singleton initialization. No HTTP registry is involved.
Keep component scanning scoped to your application. The library's controller class
is annotated for MVC and should only be registered deliberately.

Handler methods must be public instance methods of eager singleton beans, accept
one concrete command, and return its declared result. `Command<Void>` also accepts
a Java `void` handler. Duplicate registrations and invalid signatures fail startup.
Dispatch uses the final Spring proxy, including transactional advice. JDK proxies
must expose handler methods on an interface. Generic base methods must resolve
to a concrete command and its declared result on the target class. Class proxies
cannot advise final handler methods. Late and prototype handlers are rejected
when instantiated. With the default gateway and scanner, each exposed command
class without a handler triggers one startup warning, even with multiple aliases.
The scanner does not search the classpath for internal command classes.
Dispatch without a handler throws `CommandHandlerNotFoundException`.
The MVC endpoint maps this exception to an empty HTTP 500 response.
An unknown public command type still returns HTTP 400.
Runtime exceptions and errors
propagate directly. Checked exceptions are wrapped with their cause.

## Validation and interception

```java
@Component
final class RegisterUserValidator implements CommandValidator<RegisterUserCommand> {

    private final UserRepository users;

    RegisterUserValidator(UserRepository users) {
        this.users = users;
    }

    @Override
    public void validate(RegisterUserCommand command) {
        if (users.findByEmail(command.email()).isPresent()) {
            throw new CommandValidationException("Email address is already in use");
        }
    }
}
```

Spring infers the target command from the validator class, including the target
behind a Spring AOP proxy. Declare a concrete generic argument. When type erasure
prevents inference, use `CommandValidator.forType(Greet.class, command -> { ... })`
or supply `commandType()`. Unresolved targets fail startup.

The first applicable interceptor wraps all later ones. Use `@Order` to determine
the order of each group. Call `chain.proceed()` to continue. Jakarta constraints
run inside interceptors before matching custom validators. Supply a
`jakarta.validation.Validator` bean for constraint checks in plain Spring.
A rejection skips the handler. Host advice determines HTTP error responses.

See the [interceptor](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/infrastructure/ExampleCommandInterceptor.java)
and [validator](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/user/RegisterUserValidator.java).

## Spring MVC

Add Spring MVC, Jackson 3 Databind, a `tools.jackson.databind.ObjectMapper` bean and a registry.
`@EnableCommandKitWeb` also enables the bus and gateway.

```java
@Configuration(proxyBeanMethods = false)
@EnableCommandKitWeb
class WebCommands {

    @Bean
    CommandTypeRegistry commandTypes() {
        return new CommandTypeRegistry(Map.of("greet", Greet.class));
    }
}
```

The only route is `POST /api/commands`. Override `commandkit.web.path` to change it.
Include an optional `CommandExecutionStore` bean to accept a UUID `idempotencyId`.
Set `commandkit.idempotency.policy` to `disabled`, `optional` or `required` to
override the default. Only keyed submissions canonicalize payloads for comparison.
See the [HTTP contract](../README.md#http-contract).

## Tests and migration

[EnableCommandKitTest](src/test/java/ovh/fahrenheit/commandkit/spring/EnableCommandKitTest.java)
shows how to test the annotations with isolated contexts.
[CommandPipelineDiscoveryTest](src/test/java/ovh/fahrenheit/commandkit/spring/CommandPipelineDiscoveryTest.java)
checks execution order. Run `mvn -pl command-spring -am test` from the root.

### Migrating earlier snapshots

- Replace `DirectCommandTypeRegistry` with `CommandTypeRegistry`. Keep your map of
  command classes. Replace the two legacy controllers and decoders with
  `new CommandController(new CommandDecoder(mapper, registry), gateway)`.
- Replace `@EnableCommandKitWeb(Mode...)` with `@EnableCommandKitWeb`. With the starter,
  replace `commandkit.web.mode` and the per-mode paths with `commandkit.web.enabled=true`
  and `commandkit.web.path`. Set `commandkit.idempotency.policy=required` if the old
  endpoint required a key. Declare MVC and Jackson explicitly if needed.
- Change clients from `PUT /command` to `POST /api/commands`. Read the business
  result on 200 and expect an empty body on 204. Read `Command-Id` and
  `Idempotency-Replayed` from headers instead of parsing a 202 receipt.
- Replace `IdempotentCommandGateway.submit` with `CommandGateway.execute`.
  Implement the [typed store contract](../command-core/README.md#store-contract).
  Migrate existing entries to include their original result before accepting retries.
