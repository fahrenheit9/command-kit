# Security & Authorization {#spring-security}

Your application identifies the caller. Command Kit checks whether that caller may
execute a command or read a saved result. For example, a manager who loses access
to a document must also lose access to the result of an earlier edit.

## Choose an authorization policy

| What you need | What to configure | Spring Security |
| --- | --- | --- |
| No handler restrictions | Leave handlers unannotated and keep the defaults | Optional |
| Require a signed-in caller for every Spring handler | [`commandkit.security.require-authentication=true`](#authentication-default) | Required |
| Check a role or permission on specific handlers | [`@CommandAuthorize`](#security-setup) | Required |
| Centralize application rules or use your own identity service | [`CommandAuthorizer` bean](#programmatic-authorization) | Optional |
| Combine global and per-handler rules | Register the bean and annotate selected handlers. Both checks must pass. | Required for annotations |
| Protect a plain Java gateway | [Supply an authorizer to the builder](#authorize-each-attempt) | Optional |

The [HTTP registry](./http#enable-the-endpoint) selects which commands clients can
submit. Listing a command grants no permissions. The host still controls HTTP
authentication and filters.

## How a submission is authorized

The default Spring gateway follows this order for every submission, including retries.
A denial stops the attempt before the store can reveal whether a key exists.

<div class="authorization-flow" role="group" aria-label="Default Spring gateway authorization and execution order">
  <div><strong>Gateway submission</strong>HTTP request or Java call</div>
  <div><strong>Application policy</strong>Run the CommandAuthorizer bean if present</div>
  <div><strong>Handler policy</strong>Evaluate @CommandAuthorize or apply the configured default</div>
  <div><strong>Idempotency</strong>Check key policy and, for keyed calls, resolve scope and consult the store</div>
  <div class="authorization-outcomes">
    <div><strong>Replay</strong>Return the original receipt and result</div>
    <div><strong>New execution</strong>Run interceptors, validation and the handler</div>
  </div>
</div>

Direct Spring bus calls enter at the application policy and proceed from the handler
policy straight to execution. The gateway and scanner share one decision for the
same command in the same attempt. Each nested command and retry gets a fresh check.
See [what happens when access is revoked](#security-replay).

## Protect a handler {#security-setup}

With Boot, add `spring-boot-starter-security`. With explicit Spring, add `spring-security-core` and use `@EnableCommandKit` for local dispatch or `@EnableCommandKitWeb` for MVC. The host authenticates the caller and owns the HTTP filter chain. Command rules work without `@EnableMethodSecurity`.

```java
@CommandHandler
@CommandAuthorize("hasAuthority('GREET')")
public String handle(Greet command) {
    return "Hello, " + command.name() + "!";
}
```

Declare both annotations directly on the concrete service method. The default scanner parses expressions at startup. A protected handler requires an authenticated, non-anonymous caller even for a constant `true` rule. By default, an unannotated handler adds no scanner restriction. Host policies still apply.

Use `isAuthenticated()` for any signed-in user, `hasAuthority('GREET')` for an exact authority or `@access.canGreet(authentication, #command)` to call a host bean. The variable `#command` always names the payload, regardless of the Java parameter name. Keep expressions in trusted application code.

**What changes when upgrading from 0.3.x**

| Expression or setting | 0.3.x | 0.4.0 and later |
| --- | --- | --- |
| Authentication, exact authorities, `#command` and bean calls | Supported | Supported |
| Inherited authorities | Direct authorities only | Uses the host’s `RoleHierarchy` |
| Role prefix | Fixed `ROLE_` | Uses `GrantedAuthorityDefaults`, including an empty prefix |
| `hasPermission` | Always false | Delegates to the host’s `PermissionEvaluator` |
| Gateway retries | Recheck the rule before lookup | Recheck the rule with the same host settings as direct dispatch |

Review existing security beans when upgrading. The scanner resolves them at startup for protected handlers. If multiple beans of one type are available, select one with `@Primary`. Ambiguous beans, missing Spring Security support or invalid expression syntax fail startup. A custom Boot bus replaces the scanner and cannot use these annotations.

## Programmatic authorization

Use a `CommandAuthorizer` bean to apply application rules without annotations or
Spring Security. The host authenticates the caller. In this example, `CurrentUser`
is an application service that reads the current identity on each call.
Keep `commandkit.security.require-authentication` at its default `false` when
using only this mechanism.

```java
@Bean
CommandAuthorizer commandAuthorizer(CurrentUser user) {
    return command -> {
        if (!user.isAuthenticated()) {
            throw new CommandAccessDeniedException(true);
        }

        if (command instanceof DeleteUser delete && !user.canDelete(delete.id())) {
            throw new CommandAccessDeniedException(false);
        }
    };
}
```

The first denial maps to HTTP 401 and the second to 403. The original exception
propagates on Java calls. A successful host check still leaves any handler rule
or authentication requirement in force.

| Entry point | Where the host bean runs |
| --- | --- |
| Direct Spring dispatch | Before the handler rule, interceptors and validators |
| Nested Spring dispatch | Once for each child command |
| Default gateway, including MVC | Before the handler rule and any store lookup. Dispatch of the same command in this attempt reuses the decision. |
| Retry or alias | A fresh check, even for an existing result |
| Custom bus without the scanner | The default gateway applies the bean. The custom bus owns direct dispatch. |

**Upgrading to 0.7.0** — The host bean previously ran only at the default gateway.
Review scheduled jobs and internal commands that call the Spring bus directly.
For a custom gateway, use `scanner::authorize` to include the host bean and
handler rules before replay. Remove any separate call to the same host bean
from that gateway. Keep a policy intended only for the gateway private to
your gateway configuration. A direct Java call to a service method bypasses
the scanner.

## Require authentication by default {#authentication-default}

From 0.7.0, use this option when every Spring handler should require a signed-in
caller, including handlers added later. Set it in Boot's `application.properties`
or in the Spring `Environment` before initializing `@EnableCommandKit` or
`@EnableCommandKitWeb`.

```properties
commandkit.security.require-authentication=true
```

For example, consider an unannotated `ViewProfile` handler and a `DeleteUser`
handler marked with `@CommandAuthorize("hasRole('ADMIN')")`.

| Caller | ViewProfile | DeleteUser |
| --- | --- | --- |
| Missing or anonymous | 401 | 401 |
| Signed in without the admin role | Allowed | 403 |
| Signed in with the admin role | Allowed | Allowed |

The table shows the default MVC mapping when the host permits the request to
reach the gateway. The option leaves the filter chain and HTTP allowlist
unchanged. Aliases share the rule of their registered command class.

- **Direct and nested dispatch** through the scanner checks authentication even
  for internal commands. Denial raises `CommandAccessDeniedException`. Review
  scheduled jobs and background tasks before enabling this option.
- **Default gateway** invokes the scanner's combined host and handler policy
  before looking up any retry key. Both checks run again on every replay.
  Authentication alone does not isolate cached results. [Scope private retries](#security-scope).
- **Custom gateway** implementations own pre-replay authorization. Include
  `scanner::authorize` alongside host checks when building your gateway.
  Direct service calls and standalone Java buses bypass the scanner.

The default is `false`. Leave it disabled for a mix of anonymous and protected
handlers and annotate the protected methods explicitly. With the option enabled,
even a constant `true` expression requires authentication.

Only `true` and `false` are accepted, ignoring case and surrounding whitespace.
Invalid values fail startup. Enabling the option requires `spring-security-core`.
Boot also rejects the option when a custom bus replaces the scanner. In that case
leave it disabled and enforce the policy in your own bus and gateway. Spring
Security remains optional when the option is disabled and no handler declares
`@CommandAuthorize`.

## Role hierarchy {#security-roles}

Suppose a rule requires `hasRole('MANAGER')`. By default, a caller with only `ROLE_ADMIN` lacks that role. Declare a hierarchy in your Spring configuration to grant managers the user role and administrators both roles.

```java
@Bean
static RoleHierarchy roleHierarchy() {
    return RoleHierarchyImpl.fromHierarchy("""
            ROLE_ADMIN > ROLE_MANAGER
            ROLE_MANAGER > ROLE_USER
            """);
}
```

With this bean, both `ROLE_ADMIN` and `ROLE_MANAGER` satisfy the rule. A caller with only `ROLE_USER` still fails. Without a hierarchy bean, only directly granted authorities count.

## Custom role prefixes {#security-prefix}

For authorities such as `APP_MANAGER`, set the role prefix to `APP_`. Explicit Spring applications need `spring-security-config` for `GrantedAuthorityDefaults`. The Boot security starter includes it. Replace the previous hierarchy with this one so its entries match the actual authority names.

```java
@Bean
static GrantedAuthorityDefaults authorityDefaults() {
    return new GrantedAuthorityDefaults("APP_");
}

@Bean
static RoleHierarchy roleHierarchy() {
    return RoleHierarchyImpl.fromHierarchy("""
            APP_ADMIN > APP_MANAGER
            APP_MANAGER > APP_USER
            """);
}
```

Keep the expression `hasRole('MANAGER')` unchanged. It now checks `APP_MANAGER`. To accept a bare `MANAGER` authority, use `new GrantedAuthorityDefaults("")` and adjust the hierarchy accordingly. Without a defaults bean, the prefix is `ROLE_`. The expression `hasAuthority('APP_MANAGER')` always uses the complete name.

## Document permissions {#security-permissions}

A manager may edit only some documents. You can call an application bean directly with `@documentAccess.canEdit(authentication, #command.documentId)`. If your application already exposes a Spring Security `PermissionEvaluator`, reuse it through `hasPermission`. A setting private to a method security expression handler is invisible to the command scanner.

The following example uses Java’s `UUID` and `Serializable`. Put the public types in separate files. The application supplies a `Documents` bean that checks current access against trusted server data and persists updates.

```java
public record UpdateDocument(UUID documentId, String content) implements Command<Void> {
}

public interface Documents {

    boolean canEdit(Authentication caller, UUID documentId);

    void update(UUID documentId, String content);
}
```

Register the evaluator as a Spring component. Both overloads use the same policy. Unknown targets, resource types and actions return false.

```java
@Component
public class DocumentPermissions implements PermissionEvaluator {

    private final Documents documents;

    public DocumentPermissions(Documents documents) {
        this.documents = documents;
    }

    @Override
    public boolean hasPermission(Authentication caller, Object target, Object permission) {
        return target instanceof UpdateDocument command
                && hasPermission(caller, command.documentId(), "Document", permission);
    }

    @Override
    public boolean hasPermission(Authentication caller, Serializable id,
                                 String type, Object permission) {
        return "Document".equals(type)
                && "EDIT".equals(permission)
                && id instanceof UUID documentId
                && documents.canEdit(caller, documentId);
    }
}
```

Use `hasPermission(#command, 'EDIT')` to pass the entire command, or `hasPermission(#command.documentId, 'Document', 'EDIT')` to pass only its resource ID and type. Without an evaluator bean both forms return false. Keep document content, identifiers and caller details out of evaluator logs.

## Combine roles and permissions {#security-combined}

With the `APP_` hierarchy and evaluator above, the following service requires a manager role and edit access to the requested document.

```java
@Service
public class DocumentApplicationService {

    private final Documents documents;

    public DocumentApplicationService(Documents documents) {
        this.documents = documents;
    }

    @CommandHandler
    @CommandAuthorize("""
            hasRole('MANAGER') and
            hasPermission(#command.documentId, 'Document', 'EDIT')
            """)
    public void handle(UpdateDocument command) {
        documents.update(command.documentId(), command.content());
    }
}
```

**Decisions for one document with the APP_ hierarchy**

| Caller | Granted authority | Can edit? | Decision |
| --- | --- | --- | --- |
| Alice | `APP_ADMIN` | Yes | Allow through inherited manager role |
| Bob | `APP_MANAGER` | Yes | Allow |
| Charles | `APP_USER` | Yes | Deny because the role is missing |
| David | `APP_ADMIN` | No | Deny because edit permission is missing |
| Emma | `APP_MANAGER` | No | Deny because edit permission is missing |

## Revoked access on replay {#security-replay}

For HTTP, [allowlist](./http) `UpdateDocument` and configure a [scoped execution store](./storage). Assume Alice stays signed in and the HTTP filters let the request reach the controller.

1. Alice submits an update with a fresh retry key. Both checks pass. The store commits the update and receipt. The void handler produces HTTP 204.
1. While she still has access, Alice repeats the same request. The gateway checks her permissions again. The store returns the original receipt with `Idempotency-Replayed: true`. The handler runs only once across both calls.
1. The application revokes Alice’s edit permission. She still holds `APP_ADMIN` and retries with the same key and payload. The evaluator now returns false. The gateway stops before scope resolution or store access.

```http
HTTP/1.1 403 Forbidden
Cache-Control: no-store
```

The MVC adapter returns an RFC 9457 problem without execution headers. It returns HTTP 401 for a missing or anonymous caller. Direct dispatch raises `CommandAccessDeniedException`. See the [denied retry sequence](./sequences#denied-retry) and the [authorization tests](https://github.com/fahrenheit9/command-kit/blob/main/command-spring/src/test/java/ovh/fahrenheit/commandkit/spring/CommandExpressionTest.java).

## Authorize each attempt

In plain Java, pass your own policy to the gateway. Here `permissions` is an application service that throws on denial.

```java
CommandAuthorizer policy = command -> permissions.requireAccess(command);
var gateway = CommandGateway.builder(bus).authorizer(policy).executionStore(store).build();
```

The gateway binds metadata, then checks the supplied policy before retry policy, scope resolution or storage. Spring wires the combined scanner policy independently of bus decorators. When building a gateway manually, include `scanner::authorize` for Spring handlers. Use `PERMIT_ALL` only for unrestricted results. A new submission rechecks current rights. In plain Java, a policy supplied only to the gateway does not cover direct bus calls. If a stored result needs a separate read permission, enforce it in your store.

## Isolate retries by user {#security-scope}

With Spring Security on the classpath, the default gateway warns when it accepts global keys. To isolate private results, supply a `ScopedCommandExecutionStore` and the following bean.

```java
@Bean
IdempotencyScopeResolver idempotencyScopeResolver() {
    return SpringSecurityIdempotencyScopeResolver.byPrincipal();
}
```

Use this resolver only when `Authentication.getName()` is stable and unique across tenants and issuers. Otherwise supply a trusted mapping with `SpringSecurityIdempotencyScopeResolver.by(...)`. Both factories reject anonymous keyed calls, even for public commands. Unkeyed calls skip scope resolution. Review [scope migration](./storage) before switching to avoid executing previous retries again.

::: tip
**Method advice alone cannot protect a stored result.** A replay skips interceptors, validators and the handler, including method-level checks such as `@PreAuthorize`. If permissions change after the first call, verify access again before disclosing the saved response.
:::

Two users sharing a workspace scope can match the same key, type and payload. Include a verified user ID in the scope when results are private to a user. This gives each user an independent execution for that key. For globally unique operations, enforce uniqueness in the domain and check access to the saved result separately.

Derive identity from authenticated server state. Treat correlation IDs, payload fields and retry keys as client input. Keep credentials and sensitive data out of metadata and logs.

## Log command outcomes safely {#safe-logging}

Enable `commandkit.logging.enabled=true` in Boot to log the command class and execution outcome. The [structured log](./observability#structured-execution-logs) includes duration, correlation ID and the exception class on failure. Replays skip the interceptor.

For structured logs, select fields such as the server command ID, correlation ID and replay flag. Serializers can read record fields directly, bypassing `toString()` redaction. Keep request bodies, commands, results, raw retry keys and fingerprints out of logs. Jackson’s `WRITE_ONLY` still allows a record’s generated string to include a password.
