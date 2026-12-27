# Context and metadata

Read the current attempt inside a handler or interceptor. Nested commands get a new command ID and retain the operation’s correlation ID. The immediate parent supplies the causation ID. The context stays on the calling thread.

```java
var context = CommandContext.current().orElseThrow();
var operation = context.correlationId();
var attempt = context.commandId();
var parent = context.causationId();
```

The root has a null parent. A nested dispatch inherits metadata and receives its own attempt ID, even on another bus. Supply each retry key explicitly. The previous context is restored on success or failure. Other threads do not inherit it.

## Attach a hostname and current user

Register one optional provider. Here `CurrentUser` is an application service returning an `Optional<String>` from trusted server state. Read it inside the lambda so each request sees its own user.

```java
@Bean
CommandMetadataProvider commandMetadataProvider(
        @Value("${HOSTNAME:unknown}") String hostname, CurrentUser user) {

    return () -> {
        var attributes = new HashMap<String, String>();
        attributes.put("hostname", hostname);
        user.id().ifPresent(id -> attributes.put("userId", id));

        return attributes;
    };
}
```

Read `context.metadata().attributes()` in a handler. The provider runs once per root before scope resolution, including retries. Children share the immutable snapshot. The library never copies arbitrary headers or the request principal into metadata. Adding a user ID leaves the retry scope unchanged.

## Share metadata across synchronous calls

```java
var metadata = new CommandMetadata(null, Map.of("locale", "en"));
String greeting = CommandContext.withMetadata(metadata,
        () -> bus.dispatch(new Greet("Ada")));
```

A null correlation ID generates a UUID. Use `currentMetadata()` between calls inside the callback. Each root merges the supplied attributes with a fresh provider snapshot. Duplicate names, nulls, blank keys or values and control characters fail before execution. An active scope cannot be replaced.
