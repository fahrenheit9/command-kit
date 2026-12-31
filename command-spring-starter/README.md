# Spring Boot starter

Add `ovh.fahrenheit.commandkit:command-spring-starter` to a Java 21+ Spring Boot 4.2
application to auto-configure a command bus for the write side of CQRS.
Start with the [local example](../examples/spring-bus). No annotation
or HTTP dependency is needed. The starter includes Jakarta validation support.

The default gateway discovers ordered `CommandObserver` beans and an optional
`CommandFailureClassifier`. An optional `CommandAuditExtractor` bean explicitly
selects fields for all observers after gateway authorization. No command fields
are shared by default. See [gateway lifecycle and audit](../docs/guide/audit.md).

## Defaults and overrides

| Property | Default | Effect |
| --- | --- | --- |
| `commandkit.enabled` | `true` | Enable the starter's auto-configuration |
| `commandkit.security.require-authentication` | `false` | [Require authentication](../docs/guide/security.md#authentication-default) for unannotated Spring handlers |
| `commandkit.observation.enabled` | `false` | Use the host `ObservationRegistry` for [metrics and traces](../docs/guide/observability.md) |
| `commandkit.logging.enabled` | `false` | Register the execution logging interceptor |
| `commandkit.web.enabled` | `false` | Expose the command endpoint in Spring MVC |
| `commandkit.web.path` | `/commands` | Set the POST path relative to the application context, starting with `/` |
| `commandkit.web.check-handlers` | `true` | [Check public command mappings](../docs/guide/http.md#local-handler-checks) when a local scanner is available |
| `commandkit.web.validation-details` | `false` | Include [public validation codes](../docs/guide/http.md#validation-feedback) on HTTP 400 |
| `commandkit.web.openapi.enabled` | `false` | With `command-spring-openapi`, publish [OpenAPI 3.1](../docs/guide/openapi.md) at the command path plus `/openapi.json` |
| `commandkit.idempotency.policy` | `optional` with a store, otherwise `disabled` | Accept, reject or require a retry key |

The starter supplies
configuration metadata for IDE completion. Use the starter or the explicit
[Spring annotations](../command-spring/README.md) for a given integration.

- A [`CommandAuthorizer` bean](../docs/guide/security.md#programmatic-authorization)
  applies to direct and nested scanner dispatch and default gateway attempts,
  including replays. With an external bus the default gateway still enforces it.
- A host `CommandBus` replaces the default scanner. The host then owns discovery,
  validation and interception. The starter rejects annotated `@CommandAuthorize`
  methods and `commandkit.security.require-authentication=true` when the scanner is absent.
- The starter provides a `CommandGateway` even without HTTP. Supply a
  `CommandExecutionStore` bean for replay protection. A custom `CommandGateway`
  replaces the default UTC gateway and owns its policy.
- The logging option registers `CommandLoggingInterceptor` unless one already exists.
  It records type and outcome at DEBUG and failures at WARN.
- Web auto-configuration requires `command-spring-web` and a servlet application with MVC and Jackson 3.
  A host decoder or matching controller takes precedence. The starter supplies
  no implicit command allowlist and no execution store.
- The [OpenAPI module](../command-spring-openapi/README.md) is optional.
  Without it, enabling the document has no effect on the HTTP endpoint.

## Expose the HTTP endpoint

Add [command-spring-web](../command-spring-web/README.md) at the same version as
this starter and `org.springframework.boot:spring-boot-starter-webmvc`.
The starter declares `command-spring-web` as an optional Maven dependency.
Its HTTP auto-configuration activates only when the application includes that
module and explicitly enables HTTP in a servlet application with MVC and Jackson 3.

For the greeting service from the [quick start](../README.md#quick-start),
add this bean to your configuration.

```java
@Bean
CommandTypeRegistry commandTypes() {
    return new CommandTypeRegistry(Map.of("greet", Greet.class));
}
```

Enable the endpoint in `application.properties`.

```properties
commandkit.web.enabled=true
commandkit.web.path=/commands
```

```sh
curl -i -X POST http://localhost:8080/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"greet","data":{"name":"Ada"}}'
```

Expect HTTP 200 and `Hello, Ada!`. Each POST executes independently.

## Enable replay protection

Supply a `CommandExecutionStore` bean and send an `idempotencyId` alongside
`type` and `data`. This UUID belongs to the envelope. By default, requests without
a key run directly and requests with a key use the store. To require a key for
every submission through this gateway, configure the following property.

```properties
commandkit.idempotency.policy=required
```

With `disabled`, supplied keys are rejected with HTTP 400. Explicit `optional` and
`required` fail startup without a store. These policies apply to gateway calls
including non-HTTP use. Direct calls to `CommandBus.dispatch` bypass the gateway.

Authenticate and authorize callers before replay lookup. Scope keys to the caller
or tenant and protect saved results. See the [web demo](../examples/spring-demo)
and the [policy table](../README.md#idempotency-policy).

## Provide command metadata

Declare one optional bean to combine infrastructure details and current
user information. In this example, `CurrentUser` is a host service whose
`id()` returns an `Optional<String>` based on authenticated server state.
It returns an empty value for anonymous or scheduled work.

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

Keep the bean stateless. Read the user inside the lambda and create a fresh
map on each call. The default bus and gateway invoke it once per root command,
including new submissions served by replay. Nested commands inherit the same
snapshot. A scheduled command needs no HTTP request.

The provider preserves `Correlation-Id`. Avoid reusing keys supplied through
`CommandContext.withMetadata`. Duplicate names or a provider failure stop the
command before lookup. Adding `userId` does not automatically isolate retries.
See [ADR 0009](../docs/adr/0009-single-command-metadata-provider.md) for the
single-provider decision.

## Spring Security

The default scanner uses the application's `RoleHierarchy`, `PermissionEvaluator`
and `GrantedAuthorityDefaults` beans for direct dispatch and gateway retries.
See [command expression settings](../command-spring/README.md#customize-command-expressions)
for defaults and a custom prefix example.

Add `spring-boot-starter-security` and configure authentication in the host.
Command Kit leaves the filter chain unchanged. See [handler rules](../command-spring/README.md#command-authorization)
for `@CommandAuthorize`. The default gateway warns when Spring Security is on
the classpath and keyed requests use global scope. To isolate private results,
provide a `ScopedCommandExecutionStore` and this bean.

```java
@Bean
IdempotencyScopeResolver idempotencyScopeResolver() {
    return SpringSecurityIdempotencyScopeResolver.byPrincipal();
}
```

The scope uses `Authentication.getName()`. Use it only when names are stable
and unique across all issuers and tenants. Otherwise use
`SpringSecurityIdempotencyScopeResolver.by(auth -> IdempotencyScope.of(tenant.requireId(), auth.getName()))`
with a trusted host tenant service. Both factories reject anonymous keyed calls,
including public commands. Unkeyed calls skip the resolver.

**Changing the scope can execute old retries again.** Migrate records with
verified ownership or drain the retry window first. Never fall back to a
global record on a scoped miss.

## Isolate retry keys

Retry keys are global by default. For workspace isolation, register a
`ScopedCommandExecutionStore` and one resolver bean. In this example,
`CurrentWorkspace` is an application service that returns a verified
workspace ID or throws if the workspace is unavailable.

```java
@Bean
IdempotencyScopeResolver idempotencyScopeResolver(CurrentWorkspace workspace) {
    return () -> IdempotencyScope.of("workspace", workspace.requireId());
}
```

The default gateway uses the bean with or without MVC. No property or
command metadata is required. The resolver runs once per permitted keyed
submission. If it fails, the gateway stops before lookup or execution.
Unkeyed requests follow the configured policy. A custom gateway
owns its own configuration. See [scope and storage requirements](../command-core/README.md#scoped-retry-keys).

When using Spring transactions on a scoped store, put `@Transactional` on
the public `executeScoped` implementation. The gateway calls that method
through the store proxy for both global and custom scopes. Ensure the
business writes, receipt and result participate in the same transaction.

## Compatibility

The reactor tests Spring Boot 4.2.0 on Java 21 and 25. MVC uses Jackson 3.

### Native images

JVM support does not establish native-image compatibility. Handler discovery
inspects methods at runtime, JDK proxies need their interface sets, and Jackson
needs access to application payload and result types. Assess AOT hints against
the host registry and exercise both dispatch and HTTP in a native executable
before claiming support. Native images are outside the verified matrix.

## Lazy initialization

Leave `spring.main.lazy-initialization=false` (the default) or mark each local handler
service with `@Lazy(false)`. For a service supplied by a factory, put the annotation
on the `@Bean` method. Other beans can stay lazy. Custom buses and gateways that
route externally need no local handlers. See [handler initialization](../command-spring/README.md#handler-initialization).
