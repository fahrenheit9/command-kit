# ADR 0019 — Keep a classpath API and check internal dependencies

**Status** · Accepted

## Context

The Spring scanner builds a dispatcher from methods it discovers at startup.
Java requires public visibility for this call across packages. The dispatcher
is still an implementation detail. Applications that build a bus directly
can use `CommandBus.builder()` and `CommandBusBuilder`.

## Decision

Support the classpath for 0.8. Public and protected Java members in the
published libraries outside `.internal` packages form the compatibility
surface reviewed by japicmp. Internal types may change without a migration
period. Application code should use the following entry points.

| Use | Supported entry points |
| --- | --- |
| Dispatch | `Command<R>`, `CommandBus`, `CommandBus.builder()` |
| Submit and retry | `CommandGateway.builder(bus)`, `CommandSubmission`, `CommandExecutionStore` |
| Spring integration | `@EnableCommandKit`, `@CommandHandler`, `@CommandAuthorize`, Boot starter |
| HTTP | `@EnableCommandKitWeb`, `CommandTypeRegistry`, generated OpenAPI |
| Tests | `command-test` doubles and `ExecutionStoreContract` |

The following adapters need internal types across artifacts.

| Consumer | Provider | Internal types |
| --- | --- | --- |
| Spring scanner | Core | CommandDispatcher |
| Boot auto-configuration | Spring | CommandMethods, CommandSecuritySettings, GatewayPolicySettings |
| OpenAPI | Spring Web | CommandHttpResult |

After Maven verification, run `python3 scripts/check-internals.py`. CI checks
compiled dependencies in all seven libraries and the Java examples, including fully qualified uses
and nested classes. The allowlist also records same-artifact uses. It excludes
benchmarks and test code. Reflection and stored class names need
separate review.

## Module path evaluation

With the seven JARs in one directory, run the following JDK check.

```sh
java --module-path "$JAR_DIRECTORY" --add-modules ALL-MODULE-PATH --validate-modules
```

The core JAR alone passes. Both the published 0.7.1 set and the pre-rename
0.8.0 development set fail. Spring and Spring Web both contain
`ovh.fahrenheit.commandkit.spring` and `ovh.fahrenheit.commandkit.spring.internal`.
An `Automatic-Module-Name` would stabilize a name but still export every
package and leave both conflicts in place.

## Consequences

Defer manifest names and module descriptors. During the Writ migration give
Spring Web its own `ovh.fahrenheit.writ.spring.web` and `.web.internal`
packages. Keep the parent Spring packages in the Spring adapter. Document
the extra web import changes and check component discovery and metadata.
Keep the Java classpath usable throughout.

Before promising module-path support, evaluate reverse-domain names such as
`ovh.fahrenheit.writ.core` and `ovh.fahrenheit.writ.spring.web` against the
final artifacts. Validate the full dependency graph and run modular consumers
including Spring reflection and optional integrations. Explicit descriptors
would need qualified exports for internal collaborators and narrowly scoped
opens for reflection.
