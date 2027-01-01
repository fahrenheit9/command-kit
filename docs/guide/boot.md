# Spring Boot configuration

Add `writ-spring-boot-starter` and register a [service with a handler](./spring). Inject `CommandBus` for local calls. For servlet applications, follow the [HTTP setup](./http) to expose selected commands.

## Settings in application.properties

| Property | Default | Effect |
| --- | --- | --- |
| `writ.enabled` | true | Enable auto-configuration. |
| `writ.security.require-authentication` | false | [Require authentication](./security#authentication-default) for handlers without an explicit rule. |
| `writ.observation.enabled` | false | Enable [Micrometer observations](./observability) with the host registry. |
| `writ.logging.enabled` | false | Log command type and outcome at DEBUG and failures at WARN. |
| `writ.web.enabled` | false | Expose the servlet MVC endpoint. |
| `writ.web.check-handlers` | true | [Warn once](./http#local-handler-checks) per public command missing a local handler. |
| `writ.web.validation-details` | false | Enable [public field errors and approved business codes](./http#validation-feedback) on HTTP 400. |
| `writ.web.openapi.enabled` | false | Publish the [OpenAPI document](./openapi) with the optional module and MVC endpoint enabled. |
| `writ.web.path` | /commands | Choose a POST path relative to the [servlet context](./http#deployment-paths), starting with a slash. |
| `writ.idempotency.policy` | optional with a store, otherwise disabled | [Control retry keys](./idempotency#policy) for gateway calls. |

The starter provides Jakarta validation and a UTC gateway even without HTTP. A custom bus takes over discovery, validation and interception. A custom gateway owns its policy and store configuration. Supply your own store and public type registry when needed.

## Require retry keys

With a `CommandExecutionStore` bean registered, set this in `application.properties` to require a key on every gateway call.

```properties
writ.idempotency.policy=required
```

Boot binds the value to `IdempotencyPolicy` only when it creates the gateway. Plain Spring applications using `CommandGatewayConfiguration` can set the same property in the Spring `Environment`. Both accept `disabled`, `optional` and `required` case-insensitively. Omit the property to use the store-dependent default. An unknown value or a policy that needs a missing store fails startup.

## Lazy initialization

Leave `spring.main.lazy-initialization=false` (the default) or mark each local handler
service with `@Lazy(false)`. For a service supplied by a factory, put the annotation
on the `@Bean` method. Other beans can stay lazy. Custom buses and gateways that
route externally need no local handlers. See [handler initialization](./spring#handler-initialization).
