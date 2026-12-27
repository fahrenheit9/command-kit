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
| 400 | Unknown type, invalid data, unexpected payload field, invalid or repeated correlation ID, malformed or null key, or key policy violation. |
| 401 | Authentication required by a handler rule or the principal scope resolver. Empty body. |
| 403 | The authenticated caller failed a handler rule. Empty body. |
| 409 | A key already identifies different input in this scope. |
| 500 | An exposed command reached dispatch without a handler. The response is empty. |

The default scanner warns once per exposed class missing a handler, even with multiple aliases. It only checks registered public types. Internal command classes are not scanned for missing handlers.
