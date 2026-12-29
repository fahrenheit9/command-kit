---
layout: page
sidebar: false
title: Java and Spring documentation
---

<div class="landing vp-doc">
<div class="intro">
<div>

<p class="platform">Java 21+ <span>·</span> Spring Boot 4.2 <span>·</span> MIT</p>

# Business commands, clearly handled.

A synchronous, type-safe command bus for Java. Let Spring Boot discover your handlers and inject a ready-to-use bus. You can also register handlers in plain Java.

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
