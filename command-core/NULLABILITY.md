# Nullability inventory for command-core

This inventory describes the 0.7.0 development API, including protected extension
points. It distinguishes supported inputs from incidental runtime behavior.
The Java signatures do not carry nullability annotations. Kotlin callers should
use nullable types for the optional values below, including ordinary business
results when the handler permits them.

## Records and identifiers

| API | Input | What a caller can read |
| --- | --- | --- |
| [CommandContext](src/main/java/ovh/fahrenheit/commandkit/core/CommandContext.java) | Only `causationId` accepts null. | A root has no parent. A child identifies its immediate parent. `commandId()`, `metadata()` and `correlationId()` always have values. |
| [CommandMetadata](src/main/java/ovh/fahrenheit/commandkit/core/CommandMetadata.java) | A null correlation ID generates a UUID. The attributes map, keys and values are required. | Both accessors return non-null values. The no-argument constructor creates a fresh ID and an empty immutable map. |
| [CommandSubmission](src/main/java/ovh/fahrenheit/commandkit/core/CommandSubmission.java) | Command and type are required. Supply both retry key and fingerprint or omit both. | The two-argument constructor leaves both nullable accessors empty. A key without a fingerprint raises `NullPointerException`. A fingerprint alone raises `IllegalArgumentException`. |
| [CommandReceipt](src/main/java/ovh/fahrenheit/commandkit/core/CommandReceipt.java) | Only `idempotencyKey` accepts null. | An unkeyed execution has a null key. The server ID, type and acceptance time are always present. |
| [CommandExecution](src/main/java/ovh/fahrenheit/commandkit/core/CommandExecution.java) | A receipt is required. The result can be null for any reference result type. | `asReplay()` preserves the receipt and result, including null. Use `replayed()` to identify a replay. |
| `CommandId`, `IdempotencyKey`, `CommandFingerprint` | Wrapped UUIDs and fingerprint strings are required. | Each `value()` is non-null. Absence of a retry key is represented on the submission or receipt. |
| `IdempotencyScope` | The component list or varargs array and each component are required. | An empty list denotes the global scope. `components()` returns an immutable list. |

An unkeyed submission is valid under `DISABLED` or `OPTIONAL`. A keyed
submission is valid under `OPTIONAL` or `REQUIRED`. The gateway applies this
policy after construction.

## Results across dispatch and storage

A handler registered with `register` can return null. The same applies to
`CommandBus.dispatch`, `ContextualCommandBus.dispatchInContext` and `forward`,
`CommandChain.proceed` and `CommandInterceptor.intercept`. This includes the
built-in pipeline and dispatcher. An interceptor that short-circuits the
chain supplies the result itself.

| Declared command | Java result | [HTTP success](../docs/guide/http.md#commands-without-results) |
| --- | --- | --- |
| `Command<Void>` | `registerVoid` adapts a consumer to return null. | 204 with no body |
| `Command<NoResult>` | `NoResult.INSTANCE` is a deprecated marker object. | 204 with no body |
| Ordinary `Command<R>` | The handler can return a value or null. | 200 with the encoded value, including JSON `null` |

`CommandGateway.execute` expects a submission and returns a
`CommandExecution<R>`. Both store interfaces require a keyed submission,
candidate receipt and handler supplier. `executeScoped` also requires a scope.
The supplier may return null. A successful store must return an execution
object even when the result is null. Persist that outcome and replay it
without invoking the handler again.

## Context and configuration

| API | Null handling |
| --- | --- |
| `CommandContext.current()`, `currentMetadata()` | Both return non-null `Optional` objects. Between commands in a host scope only metadata is present. |
| `CommandContext.withMetadata(metadata, action)` | Supply both arguments. The callback's return value passes through, including null. |
| `CommandContext.authorizeOnce` | Supply an authorizer and command. The method relies on caller discipline and callback behavior. |
| `ContextualCommandBus.metadataProvider()` | The default returns null. A root without a provider uses explicit metadata or creates defaults. |
| [CommandGateway constructors](src/main/java/ovh/fahrenheit/commandkit/core/CommandGateway.java) | Explicit bus, authorizer, clock and policy are required. A null store is allowed only with disabled idempotency. A null resolver selects global scope. A null metadata provider falls back to the bus provider when available. |
| `CommandGateway.Builder` | Omit optional settings. All setters reject null. A store enables optional idempotency by default and requires an explicit authorizer when enabled. A configured resolver requires a scoped store. |
| `CommandBusBuilder`, dispatcher builder and `CommandPipeline` | Supply non-null types, handlers, validators, interceptors, providers and delegates. Lists and their entries must be non-null. Builders return non-null instances. |
| Gateway `withObservers` overloads | Supply non-null lists or arrays, entries, classifier and extractor where applicable. |
| `CommandFingerprinter` | Both input overloads require a value. The HMAC factory requires a key ID and key. Successful calls return non-null objects. |

## Extension callbacks

| Extension | Contract and observed behavior |
| --- | --- |
| `CommandValidator.commandType()` | Defaults to null for an unbound validator. Spring can infer a type. The core pipeline rejects an unbound validator. `forType` requires both arguments. |
| `CommandValidator.validate`, `CommandAuthorizer.authorize`, interceptor `supports` and `intercept` | The built-in paths pass a command or type and, where applicable, a context or chain. These are required inputs. |
| `CommandMetadataProvider.provide()` | Return a map with non-null keys and values. A null map fails root creation. |
| `IdempotencyScopeResolver.resolve()` | A configured resolver must return a non-global scope. Null and global results both raise `IllegalStateException`. |
| `CommandAuditExtractor.extract(command)` | Return an empty map for no attributes. A null map, key or value causes the gateway to discard the entire selection. |
| `CommandFailureClassifier.classify(cause, fallback)` | Both arguments are supplied. Returning null retains the fallback category. |
| `CommandObserver.observe(event)` | The gateway supplies an event. Its nullable fields depend on the stage below. |

### Gateway observations

| Stage | `executionId()` | `failure()` |
| --- | --- | --- |
| `SUBMITTED`, `DISPATCHING` | null | null |
| `RETURNED`, `REPLAYED` | Receipt command ID | null |
| `FAILED` | null | Failure category |

The gateway always supplies stage, command type, attempt ID, correlation ID and
an audit map. The attempt ID can differ from the execution ID on replay.

## Gaps to clarify before adding annotations

- The Javadoc of `CommandBus.dispatch` and `CommandExecution` mentions null for
  void commands but omits ordinary nullable results. Generic result positions
  and the execution wrapper need separate contracts.
- The [observation constructor](src/main/java/ovh/fahrenheit/commandkit/core/CommandObservation.java)
  copies the map and rejects null entries. It does not enforce the gateway's
  other field guarantees or stage combinations for manually constructed events.
- The gateway trusts store implementations. A broken store returning null can
  pass that value through when observers are absent. With observers the gateway
  dereferences the execution. Neither path defines a valid missing-result signal.
- `CommandValidationException` and `IdempotencyPolicyException` pass messages
  directly to their superclass, so `getMessage()` can return null.
  `CommandHandlerNotFoundException` requires a command class.
- A nullable constructor input can become a required accessor, as with
  `CommandMetadata.correlationId()`. A blanket record-component annotation
  would miss this distinction.

## JSpecify feasibility check for void commands

Consumer probes used temporary copies of `command-core` at `1cd199e`, JDK 25
with `javac --release 21`, JSpecify 1.0.1, NullAway 0.14.4 in JSpecify mode
with Error Prone 2.54.0, and Kotlin/JVM 2.2.21 targeting Java 21. The probes
tested consumer behavior. They did not check every implementation body or
run on a Java 21 VM.

The Java probe declared a record implementing `Command<Void>` and called
`registerVoid`. The Kotlin probe exercised the equivalent code below.
The final line deliberately requests a value that the handler cannot supply.

```kotlin
class Remove : Command<Void>

val bus = CommandBus.builder().registerVoid(Remove::class.java) { }.build()
bus.dispatch(Remove())
val absent: Void? = bus.dispatch(Remove())
val invalid: Void = bus.dispatch(Remove())
```

| Variant | Observed behavior |
| --- | --- |
| Current unannotated API | Both registrations compile. Kotlin can ignore the result or receive null as `Void?`. The last line compiles and throws at runtime. |
| Package marked with `@NullMarked` | Plain `Command<Void>` still compiles and has the same Kotlin runtime behavior. NullAway rejects `Command<@Nullable String>` with the implicit non-null bound. |
| Nullable upper bound on result parameters, returning `R` | NullAway distinguishes `Command<String>` from `Command<@Nullable String>`. It still allows dereferencing the result of `Command<Void>`. Kotlin still accepts the last line. |
| Same bound with `@Nullable R` on dispatch and execution result | Kotlin rejects the last line and requires nullable handling even for `Command<String>`. NullAway flags direct dereferences of both results. |

With the nullable upper bound, changing the Kotlin declaration to
`Command<Void?>` makes the compiler reject assignment to non-null `Void`.
However, `registerVoid` then rejects that command under the marked
`Command<Void>` bound. Changing the bound to `Command<@Nullable Void>`
reverses the registration mismatch for Kotlin callers. A wildcard bound
alone also fails to compile the existing Java delegation to `register`.

A separate probe annotated the optional key on `CommandReceipt`. Both tools
detected unsafe access. Kotlin recognized the nullable key even without the
annotation JAR on the consumer classpath. A plain Java registration and
dispatch also ran without that JAR. Compiling the annotated core itself
still required JSpecify, which would change the JDK-only build.

**[Decision in ADR 0018](../docs/adr/0018-jdk-only-core-nullability.md).** Keep `Command<Void>` and ignore its
dispatch result. Preserve runtime checks and document nullable results.
Defer package-wide marking until the Java and Kotlin registration contracts
and the core build dependency have an explicit compatibility plan.
