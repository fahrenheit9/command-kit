# Validation and interceptors

Spring discovers interceptor and validator beans. Use `@Order` within each group. The first interceptor wraps the rest. Calling `chain.proceed()` continues through Jakarta constraints, matching custom validators and finally the handler.

## Register the pipeline components

```java
@Component
final class TraceCommands implements CommandInterceptor {

    @Override
    public <R> R intercept(Command<R> command, CommandChain<R> chain) {
        System.getLogger("commands").log(System.Logger.Level.DEBUG,
                command.getClass().getSimpleName());

        return chain.proceed();
    }
}

@Component
final class GreetValidator implements CommandValidator<Greet> {

    @Override
    public void validate(Greet command) {
        if (command.name() == null || command.name().isBlank()) {
            throw new CommandValidationException("Name is required");
        }
    }
}
```

## Validation failures and replay

In plain Spring, provide a `jakarta.validation.Validator` bean for constraint checks. When Spring cannot infer the command type, use `CommandValidator.forType(Greet.class, validator)` or implement `commandType()`. Unresolved types fail startup. A validation failure skips the handler. Your application maps business errors to HTTP responses.

Command Kit runs synchronously. A store replay skips this entire pipeline. Spring retry advice can invoke the handler more than once within a reservation. Make those attempts safe before enabling retries.
