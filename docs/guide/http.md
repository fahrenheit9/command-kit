# HTTP API

Starting with 0.4.0, add [ovh.fahrenheit.commandkit:command-spring-web](https://github.com/fahrenheit9/command-kit/tree/main/command-spring-web) at the same version as your other Command Kit libraries. It supplies Spring MVC, Jackson 3 and the HTTP classes. When upgrading from 0.3.x, keep your Java imports, allowlist and client requests. Local dispatch needs no changes.

## Enable the endpoint

For Boot, keep `command-spring-starter`, add `org.springframework.boot:spring-boot-starter-webmvc` and enable the route in `application.properties`.

```properties
commandkit.web.enabled=true
commandkit.web.path=/commands
```

For explicit Spring MVC, use `@EnableCommandKitWeb` instead of `@EnableCommandKit` and provide a Jackson 3 `tools.jackson.databind.ObjectMapper` bean. In either setup, publish only the names clients may invoke.

```java
@Bean
CommandTypeRegistry commandTypes() {
    return new CommandTypeRegistry(Map.of("greet", Greet.class));
}
```

```bash
curl -i http://localhost:8080/commands \
  -H 'Content-Type: application/json' \
  -H 'Correlation-Id: 6d299bad-0ea7-412e-a534-ffc1a810cd72' \
  -d '{"type":"greet","data":{"name":"Ada"}}'
```

Expect `Hello, Ada!` with HTTP 200. The decoder resolves the external `type` through the registry. Send a JSON object in `data`. To retry, add a UUID `idempotencyId` alongside those fields as in the [web demo](./examples). Omit it entirely for an unkeyed call.

## Public names, versions and aliases

Since 0.6.0 the registry builder can expose several versions on the same
route. Keep the version in the existing `type` string. Each command class
has its own handler and may declare a different result type.

```java
@Bean
CommandTypeRegistry commandTypes() {
    return CommandTypeRegistry.builder()
            .versioned("CreateUser", 1, CreateUserV1.class, "CreateUser")
            .versioned("CreateUser", 2, CreateUserV2.class)
            .build();
}
```

| Request `type` | Canonical type in the receipt | Input contract |
| --- | --- | --- |
| `CreateUser.v1` | `CreateUser.v1` | `CreateUserV1` |
| `CreateUser` | `CreateUser.v1` | Same as v1 |
| `CreateUser.v2` | `CreateUser.v2` | `CreateUserV2` |
| `CreateUser.v3` | No receipt, HTTP 400 | Unknown |

`versioned` appends `.vN` for a positive integer. Use `register` for any
other spelling. Pass aliases after the class. Names are exact and
case-sensitive. The registry rejects blanks and collisions at registration.
It never infers an unversioned name, chooses a latest version or loads a class
from the request. An alias always uses the same decoder, authorization rules
and result schema as its canonical name.

### Migrating existing clients

If receipts already contain `CreateUser`, **keep that name canonical**.
The [Spring demo](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-demo)
adds a versioned spelling without invalidating old retries.

```java
CommandTypeRegistry.builder()
        .register("CreateUser", CreateUserCommand.class, "CreateUser.v1")
        .build();
```

1. Deploy the expanded registry to every server before clients send the alias.
   The existing map constructor keeps every key independent, even when two
   keys point to one class. Merging previously independent keys requires a
   receipt migration or waiting for the old retry window to expire.
2. Deprecate old spellings in client documentation. Keep accepting them while
   callers or outstanding retries still use them. Removing a name produces
   HTTP 400 before lookup. Changing the canonical name can cause HTTP 409
   against existing receipts. Never redirect an old alias to a new version.
3. For an incompatible input, operation or result change, add a separate
   version and use a fresh key for a new operation. Keep old handlers and
   stored-result readers available while old requests can replay. Replays
   return the saved result without executing the new handler.

The host compares the canonical type and the fingerprint of submitted
`data` separately. With the same scoped key, switching between an alias and
its canonical name replays the original receipt when the input matches.
Changing version or data returns 409. Object field order is irrelevant.
An omitted field, an explicit null and a supplied default remain distinct.

The injected Jackson mapper controls payload binding. Configure MVC with
the same mapper for result serialization. A naming strategy can change JSON
field names. It cannot change the envelope or relax strict decoding. Even a
retry must still decode, so keep old wire fields readable. Adding an optional
field leaves fingerprints of unchanged requests intact.

### Contract metadata

See [OpenAPI for commands](./openapi) to publish the contract and call it from JavaScript.

`registry.registrations()` is an immutable map from every accepted wire name
to its `canonicalName()` and `commandClass()`. For an OpenAPI discriminator,
include each accepted spelling and point aliases at the same schema.
Use the host mapper for wire properties, mark deprecated names in the
published contract and keep Java class names private.

## JSON decoding

The decoder accepts `data: {}`. Missing or null properties become `null` for ordinary references, `Optional.empty()` for `Optional<T>` and Java defaults for primitives. Use `Integer` when zero differs from absence. Enforce required values with a `CommandValidator` or Jakarta Validation. Without a validator, incomplete commands can reach the handler.

Deploy servers that accept a new optional field before clients send it. Older servers reject unknown fields. Retries compare submitted data before Java defaults apply. Omission, null and explicit defaults are distinct inputs.

Unknown envelope fields such as `idempotencyID` and duplicate JSON keys return HTTP 400. Integer fields require JSON integers. A `BigDecimal` field preserves the value and scale of `1.10`. Use the same decimal scale when retrying a request.

## Response headers

```http
HTTP/1.1 200 OK
Cache-Control: no-store
Command-Id: 7aa7a496-97b0-41f0-b545-28250281ef68
Correlation-Id: 6d299bad-0ea7-412e-a534-ffc1a810cd72
Idempotency-Replayed: false
```

On replay, `Command-Id` identifies the original execution, `Idempotency-Replayed` becomes true and `Correlation-Id` identifies the current operation. Supply one canonical UUID for tracing or let the server generate it. An explicit host metadata scope takes precedence.

**Default MVC responses**

| Status | Meaning |
| --- | --- |
| 200 | The business result, including a null result for a regular result type. |
| 204 | Empty body for `Command<Void>`. Success headers still apply. |
| 400 | Unknown type, failed command validation, invalid data, unexpected payload field, invalid or repeated correlation ID, malformed or null key, or key policy violation. |
| 401 | Authentication required by a handler rule or the principal scope resolver. |
| 403 | The authenticated caller failed a handler rule. |
| 409 | A key already identifies different input in this scope. |
| 500 | Missing handler, invalid host scope or unexpected execution failure. |

## Local handler checks

Boot and `@EnableCommandKitWeb` check public command classes against the local
`CommandHandlerScanner` by default, including when you replace the gateway.
Each missing class produces one startup warning across all aliases. Internal
commands are outside this check. An external bus without a local scanner skips it.

If a custom gateway deliberately routes elsewhere while a scanner is present,
set `commandkit.web.check-handlers=false`. Set it to `true` to restore the
diagnostic. The setting does not change routing or authorization.

## Deployment paths

From 0.7.0 the default POST route is `/commands`. Spring applies the application
context before the route. The optional OpenAPI document lives at the same URL
with `/openapi.json` appended.

| `server.servlet.context-path` | `commandkit.web.path` | Public POST path |
| --- | --- | --- |
| Root | Default | `/commands` |
| `/api` | Default | `/api/commands` |
| `/shop` | Default | `/shop/commands` |
| `/shop` | `/actions` | `/shop/actions` |

Both demos set `server.servlet.context-path=/api`. This also moves the user
query endpoint to `/api/users`. To preserve the pre-0.7.0 route on an existing
root application without moving other endpoints, set `commandkit.web.path=/api/commands`.
Keep the context out of the route when it already provides the prefix.
Update security matchers, reverse proxies and generated clients when changing paths.

## Migrating to 0.8.0

### Commands without results

Version 0.8.0 removes `NoResult`, deprecated in 0.7.0. Update and recompile
callers. Replace `Command<NoResult>` with `Command<Void>`. In Spring, use a
`void` handler and remove `return NoResult.INSTANCE`. With a Java bus, use
`builder.registerVoid(DeleteUser.class, service::delete)`.

Before removing an old codec, migrate its stored acknowledgements to the
store's null representation or wait until the last legacy key expires.
Keep the original receipts, scopes, fingerprints and command types intact.
Deleting receipts can repeat writes. The [PostgreSQL example](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-postgresql#register-the-store)
shows how to migrate an empty acknowledgement.

The declared type determines the status on first execution and replay.

- `Void` returns 204 with no body and the usual success headers.
- Other types return 200. A null result sends the JSON literal `null`.
- A non-null result incompatible with the declared raw type produces a generic
  500. Check the handler and stored result decoder before retrying. The write may
  already have committed.

See [the OpenAPI contract](./openapi#reading-the-contract) and [Angular result types](./typescript).

## Migrating to 0.7.0

Review the [new default command route](#deployment-paths) before upgrading.

### Envelope and payload names

Only the outer `idempotencyId` is a retry key. The host can use the same name in
`data`, including through a Jackson rename or alias. For example, a payment
provider may assign its own business reference.

```json
{
  "type": "CreatePayment",
  "idempotencyId": "550e8400-e29b-41d4-a716-446655440000",
  "data": { "amount": 100, "idempotencyId": "external-payment-123" }
}
```

Omitting the outer key makes the request unkeyed, subject to the configured policy.
An undeclared payload property still fails strict decoding. Jackson ignores and
aliases follow the host mapping. Use canonical JSON names in generated clients.
A keyed request fingerprints the submitted data before binding. Changing a
business reference or switching aliases on a retry can therefore cause HTTP 409.

## Migrating from 0.5.x

The public exception handlers `conflictingRetry()`, `denied(CommandAccessDeniedException)`,
`invalidRetryKey()` and `missingCommandHandler()` were removed from `CommandController`.
Code calling these methods directly needs to migrate to MVC advice and recompile.
Standalone MockMvc tests can use `.setControllerAdvice(new CommandHttpAdvice())`.

For string results, request `Accept: application/json` to receive a quoted,
escaped JSON string such as `"Hello, Ada!"`. Use `Accept: text/plain` for
raw text. JSON numbers and booleans remain unquoted. A 204 has no body.

The opt-in endpoint now returns RFC 9457 problems even when the previous
response was empty. For example, an unknown public command produces HTTP 400
with `Content-Type: application/problem+json` and `Cache-Control: no-store`.

```json
{
  "title": "Bad Request",
  "status": 400
}
```

An omitted `type` defaults to `about:blank`. The default response omits rejected values, exception messages and Java class
names. Jakarta constraint violations and `CommandValidationException` use 400.
A configured scope resolver returning null or global fails before store access
with `IllegalStateException` (500). Check trusted host identity and tenant
configuration before retrying. Invalid client keys still return 400.

## Validation feedback

By default, HTTP 400 responses contain no field names or business codes. From 0.7.0,
enable feedback for the default advice in Boot or in the Spring environment used by
`@EnableCommandKitWeb`.

```properties
commandkit.web.validation-details=true
```

For example, a Jakarta `@Size` violation on the first address can produce this
`application/problem+json` body.

```json
{
  "status": 400,
  "title": "Bad Request",
  "errors": [{"field": "addresses[0].zip", "code": "Size"}]
}
```

Fields are relative to `data` and use Jackson input names, including naming strategies
and `@JsonProperty`. Codes identify standard Jakarta constraints. The list is sorted
and deduplicated. Ignored fields, map keys, class-level violations, custom constraint
names and paths that cannot be mapped to public command inputs are omitted.
Malformed JSON, unknown commands and key policy failures still receive generic responses.
Treat both `errors` and `code` as optional.

For business validation, register a `CommandValidationCodeMapper` bean to select a
public constant for a known subtype of `CommandValidationException`.

```java
@Bean
CommandValidationCodeMapper validationCodes() {
    return failure -> failure instanceof OrderClosedException ? "order_closed" : null;
}
```

The example adds `"code": "order_closed"` at the top level. Codes start with an
ASCII letter and contain up to 64 letters, digits, underscores, dots or hyphens.
Return `null` for unknown failures. Never derive codes from rejected values or
exception text. Use client-side translations for messages. Higher-priority
[host advice](#custom-problem-responses) still owns any exception it handles.

## Diagnose unexpected failures

The default advice writes one `ERROR` to the `CommandHttpAdvice` logger for an
unexpected HTTP 500 even when `commandkit.logging.enabled=false`. Look up the
effective correlation UUID when available, the cause type and up to twelve code
locations. The client receives a generic problem. The diagnostic omits exception
messages, suppressed exceptions, payloads, retry keys and metadata attributes.
Expected 4xx responses do not trigger this report.

If the full cause is necessary, register higher-priority advice scoped to
`CommandController` for the specific failure type. In that handler, send the
exception directly to an access-controlled incident sink with limited retention,
then return `ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR)` with
`Cache-Control: no-store`. This replaces the default report for that failure.
Keep the sink separate from ordinary logs and restrict access because exceptions
can contain raw input. Review host logging filters and MDC configuration separately.

## Custom problem responses

Boot and `@EnableCommandKitWeb` register `CommandHttpAdvice` for
`CommandController`, including custom routes set with `commandkit.web.path`.
Register higher-priority advice to map known business failures or override
validation. Keep public details independent of exception messages.

```java
@Order(0)
@RestControllerAdvice(assignableTypes = CommandController.class)
class OrderProblems {

    @ExceptionHandler(OrderClosedException.class)
    ProblemDetail closed() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Order is closed.");
    }

    @ExceptionHandler(CommandValidationException.class)
    ProblemDetail invalid() {
        return ProblemDetail.forStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }
}
```

Unmapped application exceptions default to 500. Spring MVC errors retain
their error status. Filters that reject a request before MVC handle their own
responses. Review existing advice and filters for sensitive data.
