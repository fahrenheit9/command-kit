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

A synchronous, type-safe command bus for Java. Start with the JDK, discover handlers with Spring, or expose selected commands over HTTP.

<div class="actions">

[Get started →](./guide/quickstart) [Explore the guide](./guide/architecture)

</div>

<div class="versions">

[Stable __STABLE__](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core/__STABLE__) · [__SNAPSHOT__](./guide/installation#snapshots)

</div>
</div>

<div class="sample">
<div class="filename">Hello.java</div>

```java
record Greet(String name)
        implements Command<String> {
}

var bus = CommandBus.builder()
        .register(Greet.class, command -> {
            return "Hello, " + command.name() + "!";
        })
        .build();

bus.dispatch(new Greet("Ada"));
```

<div class="result"><span>Result</span> Hello, Ada!</div>
</div>
</div>

<div class="paths">

[Plain Java →](./guide/java)

Register a handler and dispatch a typed command with no framework dependencies.

[Spring and Boot →](./guide/spring)

Discover application services, validate commands and check permissions.

[HTTP and retries →](./guide/http)

Choose public commands and replay stored results through your own execution store.

</div>

<div class="install">
<div>

## Install with Maven

Add [command-core](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core/__STABLE__) to your project, or [choose a Spring integration](./guide/installation).

[View on GitHub ↗](https://github.com/fahrenheit9/command-kit)

</div>
<div>

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-core</artifactId>
    <version>__STABLE__</version>
</dependency>
```

</div>
</div>
</div>
