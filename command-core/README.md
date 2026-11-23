# Command core

A framework-neutral Java command pipeline. Production code depends only on the JDK.

- `Command<R>`: typed business payload marker, with no transport or idempotency fields.
- `CommandHandler`: runtime method metadata, with no Spring dependency.
- `CommandBus` / `CommandDispatcher`: synchronous routing to one handler, returning the result type declared by the command.
- `NoResult`: successful completion without an application result.
- `IdempotentCommandGateway<R>`: assigns a server `CommandId` and delegates durable replay handling to `CommandExecutionStore<R>`.
- `IdempotencyKey`: client retry identity, distinct from the server execution identity.
- `CommandReceipt`: technical acceptance metadata, separate from the handler's business result.

An execution-store adapter must reserve the retry key atomically, reject a conflicting type/payload,
execute the supplied handler only for a new key, persist its result in the same transaction, and
return the original receipt on replay. Handler or persistence failure must roll back the reservation.
The caller must provide a canonical payload representation; the Spring adapter produces canonical JSON.

The library deliberately contains no message model, outbox schema, JDBC code, or application migrations.
The host application owns persistence and the atomic persistence of `R`.

Build and test from the repository root:

```sh
mvn -pl command-core -am test
```
