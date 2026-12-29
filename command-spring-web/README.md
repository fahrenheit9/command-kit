# Spring MVC transport

Use this module to expose selected commands over HTTP. It includes
`command-spring`, Spring MVC and Jackson 3 Databind as transitive dependencies.
The web module has no Spring Boot runtime dependency. The application supplies
the servlet runtime.

## OpenAPI

Add [command-spring-openapi](../command-spring-openapi/README.md) and enable
`commandkit.web.openapi.enabled=true` with the Boot MVC endpoint or explicitly
register `CommandOpenApiController` in Spring MVC. See the [OpenAPI guide](../docs/guide/openapi.md)
for a client example, migration rules and generator limits.

## Public command names

Use `CommandTypeRegistry.builder().versioned("CreateUser", 1, CreateUser.class).build()`
to expose only `CreateUser.v1`. For an existing service, keep the stored type
canonical with `.register("CreateUser", CreateUser.class, "CreateUser.v1")`.
Both spellings then share one replay identity. The map constructor continues
to treat every key as independent.

See [versions, deprecation and replay migration](../docs/guide/http.md#public-names-versions-and-aliases).

## MVC errors

From 0.7.0, unexpected HTTP 500 responses produce a [server diagnostic](../docs/guide/http.md#diagnose-unexpected-failures)
even with command logging disabled. Responses remain generic by default.
Set `commandkit.web.validation-details=true` to enable [public validation codes](../docs/guide/http.md#validation-feedback).
For manually assembled MVC, use `new CommandHttpAdvice(true, mapper, codes)` with the
decoder's mapper and a `CommandValidationCodeMapper` or `null` for Jakarta feedback alone.

## Migration from 0.5.x

- Read MVC errors as RFC 9457 `application/problem+json` instead of expecting
  empty bodies. Both Jakarta and command validation failures default to 400.
  Register higher-priority `@RestControllerAdvice` for business rules.
  [See the example](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/web/CommandErrorAdvice.java).
- Decode `application/json` strings as JSON. Request `text/plain` for raw text.
  HTTP 204 responses remain empty.
- Fix host scope resolution if a keyed request now fails with 500. The gateway
  raises `IllegalStateException` for null, global or invalid scopes.
- Boot and `@EnableCommandKitWeb` register `CommandHttpAdvice`. When assembling
  MVC manually, register it alongside the controller. In standalone MockMvc
  tests use `.setControllerAdvice(new CommandHttpAdvice())`. Direct calls to the removed
  `CommandController` methods `conflictingRetry()`, `denied(CommandAccessDeniedException)`,
  `invalidRetryKey()` and `missingCommandHandler()` are source and binary incompatible.
  Update callers and recompile them before upgrading.

## Migration from 0.3.x

Starting with 0.4.0, add this dependency to each application or library that
references the HTTP API. Set `command-kit.version` to the same version as the
other Command Kit artifacts. See [development builds](../README.md#development-snapshots)
for snapshot instructions.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-web</artifactId>
    <version>${command-kit.version}</version>
</dependency>
```

Local applications can keep `command-spring` or `command-spring-starter` alone.
Adding MVC or Jackson to a local application no longer supplies the Command Kit
HTTP classes. Without this module, setting `commandkit.web.enabled=true` alone
leaves the route absent.

The Java packages of `@EnableCommandKitWeb`, `CommandTypeRegistry`,
`CommandEnvelope`, `CommandDecoder` and `CommandController` are unchanged.
Existing imports work on the classpath. The JARs share packages, so keep them
on the classpath when combining them. The request format, response headers,
authorization checks and replay rules are unchanged.

## Choose one configuration path

- **Spring Boot** — Keep `command-spring-starter` and
  `org.springframework.boot:spring-boot-starter-webmvc`. Set
  `commandkit.web.enabled=true` and supply a
  [registry bean](../command-spring-starter/README.md#expose-the-http-endpoint).
  The starter configures the bus and gateway. In a servlet application it
  also registers this module’s controller and decoder when HTTP is enabled.
- **Explicit Spring MVC** — Use `@EnableCommandKitWeb` and provide a Jackson 3
  `tools.jackson.databind.ObjectMapper` and a `CommandTypeRegistry`.
  The annotation enables local handler discovery and the gateway.
  See the [complete configuration](../command-spring/README.md#spring-mvc).

Only allowlisted names can be submitted. See the [HTTP contract](../README.md#http-contract)
and the [MVC demo](../examples/spring-demo/README.md) for request examples.
Keep component scanning within your application so the controller is registered
through your chosen configuration.

## Verify the integration

Run `mvn -pl command-spring-web,command-spring-starter -am test` from the root.
The web module tests explicit MVC configuration without the Command Kit starter.
The starter tests exercise opt-in HTTP, custom beans and disabled configurations.
