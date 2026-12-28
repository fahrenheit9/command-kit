# HTTP API

Starting with 0.4.0, add [ovh.fahrenheit.commandkit:command-spring-web](https://github.com/fahrenheit9/command-kit/tree/main/command-spring-web) at the same version as your other Command Kit libraries. It supplies Spring MVC, Jackson 3 and the HTTP classes. When upgrading from 0.3.x, keep your Java imports, allowlist and client requests. Local dispatch needs no changes.

## Enable the endpoint

For Boot, keep `command-spring-starter`, add `org.springframework.boot:spring-boot-starter-webmvc` and enable the route in `application.properties`.

```properties
commandkit.web.enabled=true
commandkit.web.path=/api/commands
```

For explicit Spring MVC, use `@EnableCommandKitWeb` instead of `@EnableCommandKit` and provide a Jackson 3 `tools.jackson.databind.ObjectMapper` bean. In either setup, publish only the names clients may invoke.

```java
@Bean
CommandTypeRegistry commandTypes() {
    return new CommandTypeRegistry(Map.of("greet", Greet.class));
}
```

```bash
curl -i http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -H 'Correlation-Id: 6d299bad-0ea7-412e-a534-ffc1a810cd72' \
  -d '{"type":"greet","data":{"name":"Ada"}}'
```

Expect `Hello, Ada!` with HTTP 200. The decoder resolves the external `type` through the registry. Send a JSON object in `data`. To retry, add a UUID `idempotencyId` alongside those fields as in the [web demo](./examples). Omit it entirely for an unkeyed call.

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
| 204 | Empty body for `Command<Void>` or `NoResult.INSTANCE`. Success headers still apply. |
| 400 | Unknown type, failed command validation, invalid data, unexpected payload field, invalid or repeated correlation ID, malformed or null key, or key policy violation. |
| 401 | Authentication required by a handler rule or the principal scope resolver. |
| 403 | The authenticated caller failed a handler rule. |
| 409 | A key already identifies different input in this scope. |
| 500 | Missing handler, invalid host scope or unexpected execution failure. |

The default scanner warns once per exposed class missing a handler, even with multiple aliases. It only checks registered public types. Internal command classes are not scanned for missing handlers.

## Migrating from 0.5.x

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
