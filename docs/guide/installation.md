# Choose your integration

**Spring Boot** — Use `command-spring-starter` and inject `CommandBus`. HTTP endpoints are off by default.

**Plain Java** — Use `command-core` and register handlers with `CommandBus.builder()`. Only the JDK is required.

**Spring** — Use `command-spring` with `@EnableCommandKit` for local dispatch. For HTTP, add [command-spring-web](./http) and use `@EnableCommandKitWeb`.

**OpenAPI** — Add [command-spring-openapi](./openapi) to publish the command contract. It includes the MVC transport.

## Stable release

In a Spring Boot 4.2 project with Java 21+, add [command-spring-starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__) to the dependencies in `pom.xml`. Maven downloads the library from Central using its default configuration.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__STABLE__</version>
</dependency>
```

## Use a development snapshot {#snapshots}

Check the [published snapshot versions](https://central.sonatype.com/repository/maven-snapshots/ovh/fahrenheit/commandkit/command-spring-starter/maven-metadata.xml) before selecting a build. For a remote snapshot, add the following repository to your Maven project.

```xml
<repositories>
    <repository>
        <id>central-snapshots</id>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <releases><enabled>false</enabled></releases>
        <snapshots><enabled>true</enabled></snapshots>
    </repository>
</repositories>
```

Run `mvn -U verify` to refresh an existing snapshot. Alternatively, build locally with `mvn install` at the repository root. Use the dependency below and change its artifact ID to select another module.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__SNAPSHOT__</version>
</dependency>
```

Core types live in `ovh.fahrenheit.commandkit.core`. Spring adapters live in `ovh.fahrenheit.commandkit.spring`. Guide examples generally omit imports.
