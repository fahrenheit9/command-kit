# Choose your integration

**Spring Boot** — Use `command-spring-starter` and inject `CommandBus`. HTTP endpoints are off by default.

**Plain Java** — Use `command-core` and register handlers with `CommandBus.builder()`. Only the JDK is required.

**Spring** — Use `command-spring` with `@EnableCommandKit` for local dispatch. For HTTP, add [command-spring-web](./http) and use `@EnableCommandKitWeb`.

**OpenAPI** — Add [command-spring-openapi](./openapi) to publish the command contract. It includes the MVC transport.

## Maven Central

In a Spring Boot 4.2 project with Java 21+, add [command-spring-starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/__STABLE__) to the dependencies in `pom.xml`. Maven downloads the library from Central using its default configuration.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__STABLE__</version>
</dependency>
```

## Start from an empty directory

Use a JDK 21 or 25 and choose one build below. Both run the same
[Spring Boot quick start](./quickstart). The application starts and closes
its own Spring context, so no packaging plugin or web server is required.

### Maven

Save as `pom.xml` with Maven 3.9+. The compiler targets Java 21.

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <groupId>example</groupId>
    <artifactId>hello-commands</artifactId>
    <version>1</version>
    <properties>
        <maven.compiler.release>21</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>
    <dependencies>
        <dependency>
            <groupId>ovh.fahrenheit.commandkit</groupId>
            <artifactId>command-spring-starter</artifactId>
            <version>__STABLE__</version>
        </dependency>
    </dependencies>
    <build>
        <plugins>
            <plugin>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.16.0</version>
            </plugin>
            <plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>exec-maven-plugin</artifactId>
                <version>3.8.0</version>
            </plugin>
        </plugins>
    </build>
</project>
```

### Gradle

With Gradle 9.2.1, save the following as `build.gradle.kts` and create
`settings.gradle.kts` containing `rootProject.name = "hello-commands"`.

```kotlin
plugins {
    application
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("ovh.fahrenheit.commandkit:command-spring-starter:__STABLE__")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

application {
    mainClass.set(providers.gradleProperty("entry").orElse("ovh.fahrenheit.commandkit.local.LocalBusDemo"))
}
```

For the [plain Java fallback](./quickstart#plain-java), replace
`command-spring-starter` with `command-core` in the selected build and
use `Hello` as the entry point. Copy only the plain Java source in this case.

<!-- dev -->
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

For Gradle, add this repository alongside `mavenCentral()` and change the dependency version to `__SNAPSHOT__`.

```kotlin
maven {
    url = uri("https://central.sonatype.com/repository/maven-snapshots/")
    mavenContent { snapshotsOnly() }
    content { includeGroup("ovh.fahrenheit.commandkit") }
}
```

Run `mvn -U verify` to refresh an existing snapshot. Alternatively, build locally with `mvn install` at the repository root. Use the dependency below and change its artifact ID to select another module.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>__SNAPSHOT__</version>
</dependency>
```

<!-- end -->
<!-- release -->
<span id="snapshots"></span>

For snapshot builds, select Development in the version menu.
<!-- end -->

Core types live in `ovh.fahrenheit.commandkit.core`. Spring adapters live in `ovh.fahrenheit.commandkit.spring`. Guide examples generally omit imports.
