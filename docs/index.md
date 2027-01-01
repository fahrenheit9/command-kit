---
layout: page
sidebar: false
title: CQRS command bus for Java and Spring Boot
---

<div class="landing vp-doc">
<div class="intro">
<div>

<p class="platform">Java 21+ <span>·</span> Spring Boot 4.2 <span>·</span> MIT</p>

# The write side of CQRS

Command Kit is a synchronous, type-safe command bus for Java. Register handlers in plain Java or let Spring Boot discover them. Keep reads in your own [query services](./guide/modulith#separate-writes-and-reads).

<div class="actions">

[Start with Spring Boot →](./guide/quickstart) [Plain Java](./guide/quickstart#plain-java)

</div>

<div class="versions">

[Command Kit __STABLE__](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__)<!-- dev --> · [__SNAPSHOT__](./guide/installation#snapshots)<!-- end -->

</div>
</div>

<div class="sample">
<div class="filename">Spring Boot · LocalBusDemo.java</div>

```java
record Greet(String name)
        implements Command<String> {
}

@Service
public class GreetingApplicationService {

    @CommandHandler
    public String handle(Greet command) {
        return "Hello, " + command.name() + "!";
    }
}

// In a caller with an injected CommandBus
bus.dispatch(new Greet("Ada"));
```

<div class="result"><span>Result</span> Hello, Ada!</div>
</div>
</div>

<div class="paths">

[Spring and Boot →](./guide/spring)

Discover application services, validate commands and check permissions.

[Plain Java →](./guide/java)

Register a handler and dispatch a typed command with no framework dependencies.

[HTTP and retries →](./guide/http)

Choose public commands and replay stored results through your own execution store.

</div>

<div class="install">
<div>

## CQRS without prescribing your read side

Use Command Kit for writes. Configure **validation** on the command bus.
For **idempotency**, add a command gateway and supply an execution store.
The gateway checks **authorization** before looking up a previous result by key.

Keep your existing query services. Reads and writes can run locally or use any transport.
Distinct models can share a data source or use separate ones. You don't need a query bus or event sourcing.

[See how the Spring Modulith example separates writes and reads →](./guide/modulith#separate-writes-and-reads)

</div>
<div>

<img class="cqrs-diagram" src="__CQRS_DIAGRAM__" alt="The application sends commands through Command Kit to handlers and calls its own query services directly.">

</div>
</div>

<div class="install">
<div>

## Install with Maven

Add [command-spring-starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__) to your project, or [compare integrations](./guide/installation).

[View on GitHub ↗](https://github.com/fahrenheit9/command-kit)

</div>
<div>

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__STABLE__</version>
</dependency>
```

</div>
</div>
</div>
