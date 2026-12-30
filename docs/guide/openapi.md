# OpenAPI for commands

Since 0.6.0, Command Kit can publish a standalone OpenAPI 3.1 JSON document.
It describes the command POST route and only the names in the application's
`CommandTypeRegistry`. Internal handlers stay out of the contract.

## Install the optional module

Use the same Command Kit version for all modules. The OpenAPI artifact includes
the MVC transport and Swagger Core 3. Applications using only `command-spring-web`
keep their existing dependencies. The Boot starter treats both artifacts as optional.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-openapi</artifactId>
    <version>${command-kit.version}</version>
</dependency>
```

## Spring Boot

Install the [MVC endpoint](./http#enable-the-endpoint) and enable both options.
The document is disabled by default, even when the command route is active.

```properties
commandkit.web.enabled=true
commandkit.web.openapi.enabled=true
commandkit.web.path=/commands
```

```bash
curl -fsS http://localhost:8080/commands/openapi.json -o commands.json
```

For a custom POST route such as `/orders/commands`, fetch
`GET /orders/commands/openapi.json`. Use a literal path without a trailing slash.
Apply the application's access rules to the GET route as well. The document
reveals public wire names and field shapes. It grants no command permissions.

## Deployment prefix

The document separates the application prefix from the operation path. At the
origin root, `servers[0].url` is `/`. Under `server.servlet.context-path=/shop`,
fetch `/shop/commands/openapi.json`. It advertises `/shop` in `servers[0].url` and
`/commands` in `paths`. The client combines them once to POST to `/shop/commands`.

MVC derives the prefix from the current servlet mapping without embedding a host.
Behind a proxy that rewrites URLs, configure the application to use trusted
forwarded headers and have the proxy replace incoming forwarding headers.
Alternatively, set the [Angular base URL](./typescript#override-the-deployment-prefix)
to the browser-visible prefix.

## Explicit Spring MVC

With `@EnableCommandKitWeb`, register this additional bean only when the
document should be available. Use the same Jackson 3 mapper as the MVC
message converter and the command decoder.

```java
import ovh.fahrenheit.commandkit.spring.openapi.CommandOpenApiController;

@Bean
CommandOpenApiController commandOpenApiController(
        ObjectMapper mapper, CommandTypeRegistry registry, CommandGateway gateway,
        @Value("${commandkit.web.path:/commands}") String path) {
    return new CommandOpenApiController(mapper, registry, gateway, path);
}
```

## Reading the contract

- `submitCommand` accepts a JSON envelope. The request uses `oneOf` with
  `type` as discriminator. Its mapping includes every alias. Each version has
  a distinct envelope and aliases share the same schema.
- The effective gateway policy omits, allows or requires the UUID
  `idempotencyId`. A disabled policy rejects it. A retry must reuse the
  original input and key. See [versions and migration](./http#migrating-existing-clients).
- Successful responses include `Command-Id`, `Correlation-Id` and
  `Idempotency-Replayed`. The 200 response uses `anyOf` because results can
  overlap. Result schemas allow JSON null. A declared `Object` accepts any JSON value.
  `Command<Void>` and the deprecated `Command<NoResult>` return 204 without content.
  Only the outer retry key is transport metadata. See [migration examples](./http#migrating-to-0-7-0).
- Each envelope carries `x-success-status` and, for 200, `x-result-schema`
  with a local JSON pointer. Follow the mapping to select a result for a
  known request. Component numbers can change across builds.
- Default 400, 401, 403, 409 and 500 responses use RFC 9457.
  With `commandkit.web.validation-details=true`, the 400 schema also describes
  optional `errors` entries with `field` and `code`, plus an optional business `code`.
  For a manually registered `CommandOpenApiController`, pass `true` as the fifth
  constructor argument when [validation feedback](./http#validation-feedback) is enabled.
  Review [error migration and host overrides](./http#migrating-from-0-5-x).

## Client example

For generated classes and a typed Angular service, see [TypeScript integration](./typescript).

Start the [Spring demo](./examples) with
`--commandkit.web.openapi.enabled=true`. Run this JavaScript in the browser
console on the demo origin. The demo accepts `CreateUser.v1` as an alias.

```js
const spec = await fetch('/api/commands/openapi.json').then(r => r.json())
const [path, methods] = Object.entries(spec.paths)
  .find(([, item]) => item.post?.operationId === 'submitCommand')
const route = spec.servers[0].url.replace(/\/+$/, '') + path
const operation = methods.post
const schema = operation.requestBody.content['application/json'].schema
const type = 'CreateUser.v1'
if (!Object.hasOwn(schema.discriminator.mapping, type)) {
  throw new Error('Unsupported command')
}

const request = { type, data: { name: 'Ada' }, idempotencyId: crypto.randomUUID() }
async function submit(envelope) {
  const response = await fetch(route, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify(envelope)
  })
  if (!response.ok) {
    const problem = await response.json()
    throw new Error(problem.title ?? 'Command failed')
  }
  const text = response.status === 204 ? '' : await response.text()
  return {
    id: response.headers.get('Command-Id'),
    replayed: response.headers.get('Idempotency-Replayed') === 'true',
    result: text ? JSON.parse(text) : undefined
  }
}

console.log(await submit(request))
console.log(await submit(request))
```

## Generator limits

Client generators may ignore the extensions, collapse aliases or expose a
union result. Wrap the generated operation per command and test the actual
wire format. Send `Accept: application/json` for JSON string results.
A null result for a regular type can produce an empty 200 response.

Swagger Core resolves the schemas with the host Jackson mapper,
including naming strategies, ignored properties and output `@JsonValue`.
It does not execute handlers or infer arbitrary custom serializers, runtime
validation, nullability, polymorphic payloads, security filters or host error
advice. Nested and recursive models can use document-local schema references. Review these cases before publishing generated clients.
The document is independent of any application-wide Swagger UI or springdoc route.
