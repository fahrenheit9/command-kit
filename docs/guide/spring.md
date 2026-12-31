# Spring handlers

Define the payload and register the service as an eager singleton. Save each public type in its own file.

```java
public record Greet(String name)
        implements Command<String> {
}

@Service
public class GreetingApplicationService {

    @CommandHandler
    public String handle(Greet command) {
        return "Hello, " + command.name() + "!";
    }
}
```

One service can handle several related commands.

## Enable discovery

With the starter, register the [greeting service](./spring) and inject `CommandBus`. For explicit Spring configuration, enable discovery in your own configuration class.

```java
@Configuration(proxyBeanMethods = false)
@EnableCommandKit
class Commands {
}
```

- Register eager singleton beans. Each public instance method marked `@CommandHandler` accepts one concrete command and returns its declared result. A `Command<Void>` handler can return `void`.
- Expose handler methods on the interface for JDK proxies. Keep methods overridable for class proxies. Declare `@CommandHandler` and any `@CommandAuthorize` directly on the concrete service method. Annotations on interfaces or inherited methods fail startup. The bus calls the final Spring proxy so transactional advice applies.
- Call `bus.dispatch(new Greet("Ada"))` after singleton initialization. Invalid signatures and duplicate handlers fail startup. A missing handler throws `CommandHandlerNotFoundException` at dispatch.

## Handlers behind a proxy

In an application with Spring transaction management enabled, replace the
greeting service above with this implementation. The JDK proxy exposes the
method declared on `Greetings`. The scanner finds the handler on the concrete
service and calls it through the proxy, so Spring opens the transaction.

```java
public interface Greetings {

    String handle(Greet command);
}

@Service
public class GreetingApplicationService implements Greetings {

    @Override
    @CommandHandler
    @Transactional
    public String handle(Greet command) {
        return "Hello, " + command.name() + "!";
    }
}
```

With a JDK proxy, omitting `handle` from the interface makes the handler
unreachable through the proxy. With a CGLIB class proxy the interface is
optional, but the service and method must be non-final. In both cases,
keep `@CommandHandler` and any `@CommandAuthorize` on the implementation.

## Handler initialization

The scanner freezes the handler registry at startup. Since 0.4.0, startup fails if a
lazy bean still waiting for initialization declares a detectable `@CommandHandler`.
This also applies when other handlers have already registered.

Remove `@Lazy` from the service or its `@Bean` method. With global lazy initialization,
use `@Lazy(false)` on each handler service or factory method. Declare the concrete
service as the factory return type so Spring can inspect it without creating the bean.
If a factory hides the implementation behind an interface, discovery can only reject
a late handler when the bean is created. The registry stays frozen.
