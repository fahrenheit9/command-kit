# Spring Security

A manager can edit a document today and lose access tomorrow. A retry can return a saved result without invoking the handler. Place `@CommandAuthorize` on the handler so the default gateway checks the caller’s current rights before looking up that result.

## Protect a handler {#security-setup}

With Boot, add `spring-boot-starter-security`. With explicit Spring, add `spring-security-core` and use `@EnableCommandKit` for local dispatch or `@EnableCommandKitWeb` for MVC. The host authenticates the caller and owns the HTTP filter chain. Command rules work without `@EnableMethodSecurity`.

```java
@CommandHandler
@CommandAuthorize("hasAuthority('GREET')")
public String handle(Greet command) {
    return "Hello, " + command.name() + "!";
}
```

Declare both annotations directly on the concrete service method. The default scanner parses expressions at startup. A protected handler requires an authenticated, non-anonymous caller even for a constant `true` rule. Leave public handlers unannotated. Host policies still apply.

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

Register a `CommandAuthorizer` bean for additional gateway checks. In plain Java, pass your own policy to the gateway. Here `permissions` is an application service that throws on denial.

```java
CommandAuthorizer policy = command -> permissions.requireAccess(command);
var gateway = CommandGateway.builder(bus).authorizer(policy).executionStore(store).build();
```

The gateway binds metadata, then checks the supplied policy before retry policy, scope resolution or storage. Spring wires the host and scanner checks independently of bus decorators. When building a gateway manually, include `scanner::authorize` for Spring handlers. Use `PERMIT_ALL` only for unrestricted results. A new submission rechecks current rights. Direct bus calls bypass gateway-only policies. If a stored result needs a separate read permission, enforce it in your store.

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
