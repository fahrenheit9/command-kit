# Explicit Spring integration

Use `ovh.fahrenheit.commandkit:command-spring` to configure a CQRS command bus
explicitly in Spring Framework applications. Local dispatch requires neither Spring MVC nor Jackson.
For HTTP, add [command-spring-web](../command-spring-web/README.md). The
[Boot starter](../command-spring-starter/README.md) configures the same bus automatically.

## Local dispatch

```java
@Configuration(proxyBeanMethods = false)
@EnableCommandKit
class Commands {
}
```

Register your application services with Spring. Inject `CommandBus` to call
`bus.dispatch(command)` after singleton initialization. No HTTP registry is involved.
Keep component scanning scoped to your application. The library's controller class
is annotated for MVC and should only be registered deliberately.

Handler methods must be public instance methods of eager singleton beans, accept
one concrete command, and return its declared result. `Command<Void>` also accepts
a Java `void` handler. Duplicate registrations and invalid signatures fail startup.
Dispatch uses the final Spring proxy, including transactional advice. JDK proxies
must expose handler signatures on an interface. Class proxies cannot advise
final handler methods.

Declare `@CommandHandler` and any `@CommandAuthorize` together on the public
implementation method declared by the concrete service class. Keep interfaces
(including generic ones) and base classes free of both annotations. An annotated
interface, abstract method or inherited declaration fails startup, even when
the implementation repeats the annotations. When sharing logic, delegate to
an unannotated helper from the concrete handler.

Late and prototype handlers are rejected
when instantiated. With a local scanner, each exposed command class without a
handler triggers one startup warning, even with multiple aliases or a custom gateway.
Set `commandkit.web.check-handlers=false` for intentional external routing.
The scanner does not search the classpath for internal command classes.
Dispatch without a handler throws `CommandHandlerNotFoundException`.
The MVC endpoint maps this exception to an HTTP 500 problem response.
An unknown public command type still returns HTTP 400.
Runtime exceptions and errors
propagate directly. Checked exceptions are wrapped with their cause.

### Transaction boundaries

For keyed execution, configure the host store to start or join a transaction
with `PROPAGATION_REQUIRED`. A proxied `@Transactional` handler joins by
default when it uses the same transaction manager and resources. An outer
caller controls the final commit. Catching a child failure can still lead to
`UnexpectedRollbackException` if the child marked the transaction rollback-only.

Avoid `REQUIRES_NEW` for participating writes. They can survive a failed
receipt write and run again on retry. Direct dispatch and unkeyed gateway
calls leave transaction management to the application. See
[execution guarantees](../docs/adr/0014-execution-guarantees.md).

### Synchronous retries on the bus

If Spring advice retries a forwarded `dispatch` call on the same thread
with the same command instance, both invocations share the gateway's
`CommandId`. A dispatch initiated by a handler creates a child command,
even when it reuses that instance.

Command Kit does not enable automatic retries. A retry can run the handler
again within the same store reservation. The host must ensure that repeating
the business operation is safe.

## Command authorization

Add `org.springframework.security:spring-security-core` (or the Boot security
starter) to use `@CommandAuthorize`. The host supplies authentication via
Spring Security's current context. The scanner parses rules on discovered
handlers at startup. Missing security classes or invalid syntax fail startup.
No method security switch is needed.

```java
@CommandHandler
@CommandAuthorize("hasRole('ADMIN') and @access.canGreet(authentication, #command)")
public String handle(Greet command) {
    return "Hello, " + command.name() + "!";
}
```

Here `access` is a host bean. Expressions use Spring Security's standard
expression root, including `isAuthenticated()`, `hasAuthority`, `hasRole`
(default prefix `ROLE_`), `authentication` and `principal`. Use `#command`
regardless of the parameter name. Only trusted application code defines rules.
The annotation requires an authenticated, non-anonymous caller even for
a constant true expression. By default, an unannotated handler adds no scanner
restriction. Set `commandkit.security.require-authentication=true` in the Spring
environment to require authentication for those handlers too. This also applies
to internal commands. See [authentication defaults](../docs/guide/security.md#authentication-default).

Direct bus dispatch, nested commands and gateway retries enforce the rule.
Direct service calls bypass the scanner. Method security settings and
`@PreAuthorize` remain separate. A replay skips method advice.
From 0.7.0, a [`CommandAuthorizer` bean](../docs/guide/security.md#programmatic-authorization)
also applies to direct and nested Spring dispatch. The scanner calls it before
handler rules, even without Spring Security. Throw `CommandAccessDeniedException` with
`authenticationRequired` set to true for 401 or false for 403. The MVC
adapter sends a problem response without execution headers. Host filters may
reject requests earlier. Keep independent read checks in your store.

### Customize command expressions

From 0.4.0, the scanner looks up the following Spring beans at startup when
it finds a protected handler. Expose one candidate of each type you need.
Use `@Primary` to resolve multiple candidates. Ambiguous choices fail startup.

| Host bean | Effect on command rules | Default without a bean |
| --- | --- | --- |
| `RoleHierarchy` | Adds inherited authorities to role and authority checks | Direct authorities only |
| `GrantedAuthorityDefaults` | Sets the prefix for role checks such as `hasRole('READER')` | `ROLE_` |
| `PermissionEvaluator` | Evaluates `hasPermission(target, permission)` and `hasPermission(id, type, permission)` | Both return false |

For explicit Spring, add `org.springframework.security:spring-security-config`
only if you need `GrantedAuthorityDefaults`. The other two interfaces are in
`spring-security-core`. Both dependencies are optional for local applications
without protected handlers.

For example, declare these beans in your application configuration.

```java
@Bean
static GrantedAuthorityDefaults authorityDefaults() {
    return new GrantedAuthorityDefaults("APP_");
}

@Bean
static RoleHierarchy roleHierarchy() {
    return RoleHierarchyImpl.fromHierarchy("APP_ADMIN > APP_READER");
}
```

With this configuration, `hasRole('READER')` accepts `APP_READER` and
`APP_ADMIN`. Use an empty prefix for unprefixed roles. `hasAuthority`
takes the complete authority name. Hierarchy entries also use complete names.

To require an additional resource permission, expose your application's
`PermissionEvaluator` as a bean and use a rule such as
`@CommandAuthorize("hasRole('READER') and hasPermission(#command.id, 'Document', 'read')")`.
The evaluator receives the current authentication on each attempt. Revoking
access prevents a matching retry from reading the stored result. Keep sensitive
targets out of evaluator logs.

When upgrading, review existing beans because they can change which callers
pass a rule. Settings private to a method security expression handler do not
configure Command Kit. See the [dispatch and replay tests](src/test/java/ovh/fahrenheit/commandkit/spring/CommandExpressionTest.java).

### Decorating a protected bus

A replay can return a stored result without calling `dispatch`. For example,
a reader who loses access must receive a denial even when retrying their own
previously successful request. A principal scope alone cannot detect this change.

The default gateway obtains the scanner policy independently of the selected
bus. It checks the optional host authorizer first, then the scanner rules,
before resolving a scope or reading the store. A primary decorator can simply
forward `dispatch`. Remove any old `authorizer()` override.

Direct calls reach the scanner through the decorator. The scanner checks access
before its interceptors and handlers. Code in an outer decorator can run before
that check. Keep sensitive operations behind the scanner and use a
`CommandInterceptor` for work that requires prior authorization.

If you replace the gateway, supply the handler policy explicitly. For example,
with the Spring scanner, use

```java
var gateway = CommandGateway.builder(bus).authorizer(scanner::authorize).executionStore(store).build();
```

The scanner already includes the host `CommandAuthorizer` bean. When upgrading,
remove duplicate calls to that bean in a custom gateway. The scanner reuses its decision only within the
same attempt for the same command object. A new submission checks current
permissions again. A custom gateway owns these checks even if a Spring
`CommandAuthorizer` bean exists.

## Validation and interception

```java
@Component
final class RegisterUserValidator implements CommandValidator<RegisterUserCommand> {

    private final UserRepository users;

    RegisterUserValidator(UserRepository users) {
        this.users = users;
    }

    @Override
    public void validate(RegisterUserCommand command) {
        if (users.findByEmail(command.email()).isPresent()) {
            throw new CommandValidationException("Email address is already in use");
        }
    }
}
```

Spring infers the target command from the validator class, including the target
behind a Spring AOP proxy. Declare a concrete generic argument. When type erasure
prevents inference, use `CommandValidator.forType(Greet.class, command -> { ... })`
or supply `commandType()`. Unresolved targets fail startup.

The first applicable interceptor wraps all later ones. Spring sorts interceptors
by `@Order` or `Ordered`, with lower values running outermost. Equal order values
retain the order supplied by Spring. Use distinct values when the relative
order must hold across different registration sequences.

Override `supports(commandType, context)` to select an interceptor using immutable
command metadata after `supports(commandType)` succeeds. The default preserves
type-only selection. See the [execution phases](../command-core/README.md#interceptor-selection-and-execution).

Filtering out an interceptor leaves both validation stages active. Returning
without `chain.proceed()` skips all remaining stages. Jakarta constraints run
inside interceptors before matching custom validators in Spring order. Supply
a `jakarta.validation.Validator` bean for constraint checks in plain Spring.
A rejection skips the handler. MVC maps command validation failures to HTTP 400 by default.

See the [interceptor](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/infrastructure/ExampleCommandInterceptor.java)
and [validator](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/user/RegisterUserValidator.java).

## Spring MVC

Add [command-spring-web](../command-spring-web/README.md) for Spring MVC and Jackson 3
Databind. Register a `tools.jackson.databind.ObjectMapper` bean and a registry.
`@EnableCommandKitWeb` also enables the bus and gateway.

```java
@Configuration(proxyBeanMethods = false)
@EnableCommandKitWeb
class WebCommands {

    @Bean
    CommandTypeRegistry commandTypes() {
        return new CommandTypeRegistry(Map.of("greet", Greet.class));
    }
}
```

The default route is `POST /commands` relative to the application context. Override `commandkit.web.path` to change it.
Include an optional `CommandExecutionStore` bean to accept a UUID `idempotencyId`.
Set `commandkit.idempotency.policy` to `disabled`, `optional` or `required` to
override the default. Only keyed submissions compute an input fingerprint.
See the [HTTP contract](../README.md#http-contract).

### Required and optional properties

The envelope requires a JSON object in `data`. An empty object is valid.
Unknown properties and incompatible types still produce HTTP 400 before the
gateway runs. The decoder leaves required fields and business constraints to
validators. No nullability annotation is needed to omit a property.

| Record component | Missing property or explicit JSON `null` |
| --- | --- |
| `String email` or `Integer age` | `null` |
| `Optional<String> phone` | `Optional.empty()` |
| `int count` or `boolean enabled` | `0` or `false` |
| `String language` with the constructor below | `"en"` |

Use boxed types when a validator must distinguish a missing value from zero
or false. Apply deterministic defaults in the constructor for both Java and
HTTP callers. If a partial update distinguishes omission from clearing a
value, model those operations explicitly.

```java
public record Register(
        @NotBlank String name,
        @Email String email,
        Optional<String> phone,
        String language
) implements Command<String> {

    public Register {
        if (language == null) {
            language = "en";
        }
    }
}
```

With a Jakarta validator bean, `@NotBlank` rejects missing, null and blank
names. Without Jakarta Validation, register a `CommandValidator<Register>`
to enforce the same rule. Without either validator, incomplete commands can
reach the handler. A constructor that rejects an input during binding still
causes HTTP 400.

Validation runs inside the execution pipeline after authorization and any
retry lookup. A stored replay skips validation. Account for missing inputs
in authorization rules. Host advice can customize problem responses
without returning rejected values (see the [demo advice](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/web/CommandErrorAdvice.java)).

#### Rolling updates and retries

Deploy readers that accept the new optional property to every server before
clients start sending it. Older servers still reject unknown properties.
Version the public command type when the operation changes meaning.

The decoder fingerprints the original `data` tree before binding it to Java.
Unchanged input keeps its fingerprint across compatible record changes.
Omitting `language`, sending `null` and sending `"en"` are distinct requests
even if all produce the same command. Changing the data or [canonical type](../docs/guide/http.md#public-names-versions-and-aliases) for the same
scoped key returns HTTP 409. Object order and formatting are ignored. Array
order matters even for sets. Write-only inputs participate in comparison.

### Safe logging

`CommandLoggingInterceptor` emits one SLF4J event with command class, duration,
correlation ID and execution outcome. The previous MDC correlation ID is restored.
See [metrics, traces and structured logs](../docs/guide/observability.md) for optional Micrometer integration.
On failure it includes the exception class. Replays bypass this interceptor.
Enable it in Boot with `commandkit.logging.enabled=true`.

Jackson's `WRITE_ONLY` controls JSON serialization. A Java record's generated
`toString()` can still print a password. Avoid logging request bodies, decoded
commands and validation errors containing rejected values. Follow the
[core logging guidance](../command-core/README.md#safe-logging) for structured logs.

### Protect sensitive inputs

SHA-256 is the default. For passwords or predictable personal data, supply
one `CommandFingerprinter` bean with a dedicated secret managed by the host.
Both explicit MVC and Boot use this bean. The following example assumes that
the host supplies the named `javax.crypto.SecretKey` bean.

```java
@Bean
CommandFingerprinter commandFingerprinter(@Qualifier("replayKey") SecretKey key) {
    return CommandFingerprinter.hmacSha256("primary-1", key);
}
```

Use the same key and public key ID on all replicas across restarts. A change
causes conflicts for outstanding retries. Store only the fingerprint and
replay-safe execution data. See [ADR 0013](../docs/adr/0013-command-fingerprints.md)
for the encoding, rotation and legacy store migration rules.

### JSON numbers and retry comparison

The envelope accepts only `type`, `data` and optional `idempotencyId`, with
exact spelling. Unknown envelope fields and duplicate JSON keys return HTTP
400 before the gateway runs. For integer fields, send `2`. Values such as
`2.5`, `2.0` and `"2"` fail validation even with permissive MVC defaults.

The envelope reads decimal tokens directly into decimal nodes. A `BigDecimal`
field receives `12345678901234567.89` exactly and `1.10` with scale 2.
The fingerprint preserves integer versus decimal tokens and decimal scale.
Retrying with `1` instead of `1e0`, or `1.1` instead of `1.10`, can cause a conflict. Resend the same representation on retries.
A client that rounds before sending JSON or a command field declared as
`double` can still lose precision. These rules leave other MVC endpoints
and the host mapper unchanged.

### Request context

The MVC endpoint accepts one optional `Correlation-Id` UUID and returns the
effective correlation ID on success. A pre-existing host metadata scope
takes precedence. The controller leaves attributes empty by default, even
for authenticated requests. It never copies the request principal or
arbitrary headers into metadata.

Both `@EnableCommandKit` and `@EnableCommandKitWeb` support one optional
[`CommandMetadataProvider` bean](../command-spring-starter/README.md#provide-command-metadata).
It supplies fresh attributes for each root, including non-HTTP commands.

Hosts can wrap the synchronous entry point with
[`CommandContext.withMetadata`](../command-core/README.md#supply-trusted-metadata)
to share application-defined attributes. Authorization and retry isolation
remain host responsibilities.

With `@EnableCommandKitWeb`, the shared gateway picks up an optional
`IdempotencyScopeResolver` bean. See the [Spring configuration example](../command-spring-starter/README.md#isolate-retry-keys).

## Tests and migration

[EnableCommandKitTest](src/test/java/ovh/fahrenheit/commandkit/spring/EnableCommandKitTest.java)
checks local dispatch without web dependencies.
[EnableCommandKitWebTest](../command-spring-web/src/test/java/ovh/fahrenheit/commandkit/spring/EnableCommandKitWebTest.java)
checks explicit web configuration with and without storage.
[CommandPipelineDiscoveryTest](src/test/java/ovh/fahrenheit/commandkit/spring/CommandPipelineDiscoveryTest.java)
checks execution order. Run `mvn -pl command-spring -am test` from the root.

### Migrating earlier snapshots

- Replace `DirectCommandTypeRegistry` with `CommandTypeRegistry`. Keep your map of
  command classes. Replace the two legacy controllers and decoders with
  `new CommandController(new CommandDecoder(mapper, registry), gateway)`.
- Replace `@EnableCommandKitWeb(Mode...)` with `@EnableCommandKitWeb`. With the starter,
  replace `commandkit.web.mode` and the per-mode paths with `commandkit.web.enabled=true`
  and `commandkit.web.path`. Set `commandkit.idempotency.policy=required` if the old
  endpoint required a key. Add `command-spring-web` for HTTP.
- Change clients from `PUT /command` to `POST /commands`. Read the business
  result on 200 and expect an empty body on 204. Read `Command-Id` and
  `Idempotency-Replayed` from headers instead of parsing a 202 receipt.
- Replace `IdempotentCommandGateway.submit` with `CommandGateway.execute`.
  Implement the [typed store contract](../command-core/README.md#store-contract).
  Migrate existing entries to include their original result before accepting retries.

## Handler initialization

The scanner freezes the handler registry at startup. Since 0.4.0, startup fails if a
lazy bean still waiting for initialization declares a detectable `@CommandHandler`.
This also applies when other handlers have already registered.

Remove `@Lazy` from the service or its `@Bean` method. With global lazy initialization,
use `@Lazy(false)` on each handler service or factory method. Declare the concrete
service as the factory return type so Spring can inspect it without creating the bean.
If a factory hides the implementation behind an interface, discovery can only reject
a late handler when the bean is created. The registry stays frozen.
