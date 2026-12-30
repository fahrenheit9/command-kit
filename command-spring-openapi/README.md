# OpenAPI for Spring MVC

Available from 0.6.0. Add this optional module to describe the public commands
in a `CommandTypeRegistry`. It brings in `command-spring-web` and Swagger Core 3.
Applications using only the MVC transport or Boot starter do not receive Swagger
Core through Command Kit.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-openapi</artifactId>
    <version>${command-kit.version}</version>
</dependency>
```

With the [Boot starter](../command-spring-starter/README.md), configure the
[HTTP endpoint](../command-spring-web/README.md) and enable the document.

```properties
commandkit.web.enabled=true
commandkit.web.openapi.enabled=true
```

Fetch `GET /commands/openapi.json` or append `/openapi.json` to your custom
command path. The default assumes a root deployment. MVC publishes the servlet
prefix in `servers[0].url` and the command route in `paths`. Protect this route according to your application's access policy.
The document includes all allowlisted names regardless of the caller's roles.

For explicit MVC, register `ovh.fahrenheit.commandkit.spring.openapi.CommandOpenApiController`
as a bean. See the [OpenAPI guide](../docs/guide/openapi.md) for wiring and
[Angular integration](../docs/guide/typescript.md) for generated clients.
