# OpenAPI for Spring MVC

Available from 0.6.0. Add this optional module to describe the public commands
in a `CommandTypeRegistry`. It brings in `writ-spring-web` and Swagger Core 3.
Applications using only the MVC transport or Boot starter do not receive Swagger
Core through Writ.

```xml
<dependency>
    <groupId>ovh.fahrenheit.writ</groupId>
    <artifactId>writ-spring-openapi</artifactId>
    <version>${writ.version}</version>
</dependency>
```

With the [Boot starter](../writ-spring-boot-starter/README.md), configure the
[HTTP endpoint](../writ-spring-web/README.md) and enable the document.

```properties
writ.web.enabled=true
writ.web.openapi.enabled=true
```

Fetch `GET /commands/openapi.json` or append `/openapi.json` to your custom
command path. The default assumes a root deployment. MVC publishes the servlet
prefix in `servers[0].url` and the command route in `paths`. Protect this route according to your application's access policy.
The document includes all allowlisted names regardless of the caller's roles.

For explicit MVC, register `ovh.fahrenheit.writ.spring.openapi.CommandOpenApiController`
as a bean. See the [OpenAPI guide](../docs/guide/openapi.md) for wiring and
[Angular integration](../docs/guide/typescript.md) for generated clients.
