# Spring Boot configuration

Add `command-spring-starter` and register a [service with a handler](./spring). Inject `CommandBus` for local calls. For servlet applications, follow the [HTTP setup](./http) to expose selected commands.

## Settings in application.properties

| Property | Default | Effect |
| --- | --- | --- |
| `commandkit.enabled` | true | Enable auto-configuration. |
| `commandkit.observation.enabled` | false | Enable [Micrometer observations](./observability) with the host registry. |
| `commandkit.logging.enabled` | false | Log command type and outcome at DEBUG and failures at WARN. |
| `commandkit.web.enabled` | false | Expose the servlet MVC endpoint. |
| `commandkit.web.openapi.enabled` | false | Publish the [OpenAPI document](./openapi) with the optional module and MVC endpoint enabled. |
| `commandkit.web.path` | /api/commands | Choose a POST path starting with a slash. |
| `commandkit.idempotency.policy` | optional with a store, otherwise disabled | [Control retry keys](./idempotency#policy) for gateway calls. |

The starter provides Jakarta validation and a UTC gateway even without HTTP. A custom bus takes over discovery, validation and interception. A custom gateway owns its policy and store configuration. Supply your own store and public type registry when needed.

## Lazy initialization

Leave `spring.main.lazy-initialization=false` (the default) or mark each local handler
service with `@Lazy(false)`. For a service supplied by a factory, put the annotation
on the `@Bean` method. Other beans can stay lazy. Custom buses and gateways that
route externally need no local handlers. See [handler initialization](./spring#handler-initialization).
