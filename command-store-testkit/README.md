# Execution store test kit for JUnit Jupiter

Use this test artifact from 0.6.0 onwards to check a host implementation of
`CommandExecutionStore`. It depends on `command-core` and the JUnit Jupiter
API. The host chooses the engine, database and transaction manager. The
[standalone test doubles](../command-test/README.md) remain framework-free.

## Start in a clean Maven project

Use Java 21+, a current Maven Surefire 3.x plugin and your Command Kit version
as `command-kit.version`. For unreleased builds see [development snapshots](../README.md#development-snapshots).
Add the first dependency to an existing Jupiter project. Include the second
if your project does not already provide a Jupiter engine. Keep API and
engine versions aligned through your project's JUnit or Spring Boot BOM.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-store-testkit</artifactId>
    <version>${command-kit.version}</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.junit.jupiter</groupId>
    <artifactId>junit-jupiter-engine</artifactId>
    <version>5.12.2</version>
    <scope>test</scope>
</dependency>
```

Create a concrete class ending in `Test` under `src/test/java`. A subclass
inherits the tests automatically. Run `mvn test`. For a self-contained
example, [the consumer check](../scripts/check-store-contract.py) creates
a parentless Maven project with the [in-memory fixture](src/test/java/consumer/StoreContractTest.java).
That fixture also uses `command-test` in test scope.

## Connect a real store

Extend `ovh.fahrenheit.commandkit.store.testkit.ExecutionStoreContract` or
`ScopedExecutionStoreContract` for stores that support namespaces.
Implement these protected methods.

| Method | Fixture responsibility |
| --- | --- |
| `newStore(Runnable beforeReservation)` | Create an adapter over the same committed data. Run the callback on the executing thread after acquiring its independent connection and just before reservation. |
| `writeEffect(String text)` | Insert a row in the handler's transaction. |
| `committedEffects()` | Count committed business rows in the isolated test data. |
| `clock()` | Optionally replace the fixed UTC clock used for candidate receipts. |

Use Jupiter's default per-method lifecycle. Isolate or reset storage before
each test, including receipts and effect rows. Use a pool with at least two
connections. A surrounding test transaction hides commits from competing
workers. Avoid parallel tests sharing cleanup tables. If necessary, seed the
protected `key` and register `ExecutionStoreContract.Write.class` with a
nullable String codec. The conflict test uses both `write` and `write.v2`
for the same payload. Configure database timeouts to release blocked workers.

The base contract checks replay, null results, type and fingerprint conflicts,
rollback followed by retry, and two competing submissions with equal or
different inputs. The scoped contract also checks global isolation, component
order, case and ambiguous delimiters.

## Optional concurrent rollback

For adapters that wait for an active reservation, add a test like this one.

```java
@Test
void contenderTakesOverAfterRollback() throws Exception {
    // Act & Assert
    verifyConcurrentRollback(this::awaitBlockedReservation);
}
```

The owner writes an effect and waits for the second store to invoke
`beforeReservation` on its own connection. The owner then runs your bounded
probe inside its transaction before throwing to force rollback. The probe
can check database lock state. Pass `() -> { }` if lock state is unavailable.
That checks overlapping calls but cannot prove a database wait.

The contender must commit once and a third store must replay its receipt
and result without dispatch. Signals have a five-second limit and each
future has a ten-second limit. Bound database waits independently because
interrupting a Java worker may leave a database call running. If your store
times out instead of waiting, test that path separately with a short lock
timeout, no dispatch and a fresh retry after the owner resolves. Existing
adapters need no new overrides.

## Optional expiration

For stores with explicit cleanup, add a separate test. Supply the actual
completion time of the only stored row and your exclusive cleanup operation.

```java
@Test
void expiresCompletedEntries() {
    // Act & Assert
    verifyExpiry(this::completedAt, cutoff -> store.deleteCompletedBefore(cutoff, 1));
}
```

The check keeps a row at its completion instant and deletes it with a cutoff
one second later. No sleep or automatic background cleanup is needed.

See the [H2 transaction fixture](../command-spring/src/test/java/ovh/fahrenheit/commandkit/spring/TransactionalExecutionTest.java)
and [PostgreSQL fixture](../examples/spring-postgresql/src/test/java/ovh/fahrenheit/commandkit/spring/PostgresExecutionStoreIT.java).
Keep adapter-specific tests for migrations, ambiguous commits, lock timeouts
and result format changes.
