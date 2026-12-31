# Spring Modulith and simple CQRS

This example uses Command Query Responsibility Segregation (CQRS). Command Kit handles the write side through typed commands. The application exposes reads through a regular Java interface.
The [runnable application](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-modulith)
creates a user, looks up the user and places an order. Both paths use the same H2 database.

## Run the application

From the repository root with Java 21+ and Maven 3.9+, run the tests and start the JAR.

```bash
mvn -pl examples/spring-modulith -am verify
java -jar examples/spring-modulith/target/spring-modulith-*.jar
```

Look for `Created order <uuid> for Ada`. Each run starts with an empty database.
The application closes its Spring context after printing the result.

## Separate writes and reads

The application root composes both modules. The result type of each command
determines what `dispatch` returns. The query service returns an optional view.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/ModularDemo.java

| Module | Public contracts | Internal implementation |
| --- | --- | --- |
| `user` | `CreateUserCommand`, `UserId`, `UserQueryService`, `UserView` | User handler and repository |
| `order` | `CreateOrderCommand`, `OrderId` | Order handler, domain service and repository |

The repository implements the query interface. A caller can read a view without
gaining access to insert operations. The read shares the write database, so a
query after commit sees the new user. A separate asynchronous projection could lag.

## Onion architecture inside each module

| Layer | Responsibility |
| --- | --- |
| `domain` | Business identities, the order model and its creation rule. `Order` and `OrderId` share the same package. |
| `application` | Commands, transactional handlers, repository interfaces and public queries. |
| `infrastructure` | JDBC implementations and Spring wiring. |

The [layer test](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-modulith/src/test/java/ovh/fahrenheit/commandkit/modular/OnionArchitectureTest.java)
keeps JDBC and infrastructure out of the application layer. Domain classes use Java
and other domain types. The only permitted framework annotation is Modulith's
`@NamedInterface`, used on `UserId` and `OrderId` individually. ArchUnit checks the exact
list of exposed domain types and rejects package-wide domain exports.
This narrow exception lets another module refer to an identity without exposing
`Order` or `OrderService`. The annotation supplies module metadata. Creating an
order requires no Spring context.

## Enforce module boundaries

Spring Modulith recognizes the direct subpackages of the application as modules.
The order module declares its allowed dependencies in `order/package-info.java`.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/package-info.java

Each module declares its dependencies in a root `package-info.java`. The user
module exposes its identity directly on the record. Another public class added
to `user.domain` therefore stays internal by default.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/user/domain/UserId.java

The `user.application.query` package intentionally groups the public read contracts.
Its `package-info.java` exposes all public types in that package as `queries`.
Keep query implementations in infrastructure.

The user module declares an empty dependency list. The order module can use
the user identity and query contracts. The application root can dispatch the
public commands. The handlers are public methods on eager singleton services
in `application`. They stay outside the named interfaces, so other modules
cannot call them directly under Modulith's rules. See [handler discovery](./spring).

The [architecture test](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-modulith/src/test/java/ovh/fahrenheit/commandkit/modular/ModularDemoTest.java)
checks that both modules exist and calls `ApplicationModules.verify()`. Importing
`user.application.UserApplicationService` from `order` would fail verification.

**A shared bus can hide dependencies.** A reference to a concrete command is visible
to static analysis. A generic dispatcher accepting arbitrary commands from a registry
can route across modules without a direct import. Keep orchestration explicit, narrow
public contracts and test allowed flows. Architecture checks do not authorize callers.
For HTTP exposure, restrict the [public registry](./http) and configure [authorization](./security).

The standard starter discovers both handlers. Only the example needs Modulith
annotations and the test verifier. The core stays independent of query infrastructure.

## Commit the order and outbox together

The application service owns the transaction and translates a missing user into a command validation error.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/application/OrderApplicationService.java

The domain service creates an order only for an existing user. It takes a
predicate for checking user existence. Spring wires that predicate to the public
user query interface in the infrastructure layer.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/domain/OrderService.java

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/infrastructure/OrderConfiguration.java

The [isolated domain tests](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-modulith/src/test/java/ovh/fahrenheit/commandkit/modular/OrderServiceTest.java)
pass a predicate that recognizes one user. Two orders for that user have distinct
IDs. For a missing user, the service returns an empty `Optional` before persistence.
Run the tests without starting Spring or H2.

```sh
mvn -pl examples/spring-modulith -am test -Dtest=OrderServiceTest -Dsurefire.failIfNoSpecifiedTests=false
```

The application owns the persistence port, `OrderRepository`. Its single operation
`saveWithOutbox` tells the adapter to save both the order and a record of what
happened. The handler never needs to know the table names or issue SQL.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/application/OrderRepository.java

The JDBC adapter implements the port inside the handler's transaction.

<<< ../../examples/spring-modulith/src/main/java/ovh/fahrenheit/commandkit/modular/order/infrastructure/JdbcOrderRepository.java

Both inserts use one data source and the same Spring transaction. The rollback test
adds a constraint that rejects `OrderCreated`. The order insert succeeds first, then
the outbox insert fails. Both tables remain empty. The user survives because the
earlier dispatch committed separately. Direct bus calls provide no retry deduplication.
See [gateway and retries](./idempotency) for keyed execution.

The user lookup checks existence at read time. If you add concurrent user deletion,
choose a policy for orders that reference a deleted user. Module verification cannot
enforce database invariants or detect SQL that reaches into another module's tables.

The command `CreateOrderCommand` requests a change. The outbox records the
past-tense event type `OrderCreated` because the change has taken place when the
transaction commits. Its name is a stored contract independent of Java class names.
The event ID identifies the occurrence and the order ID identifies the order.
The order table remains the source of state. This demo stops at local
persistence and discards H2 data on exit. For durable delivery, use persistent storage,
publish committed rows through a relay and deduplicate by event ID at the consumer.
A relay can crash between publication and acknowledgement. See the
[PostgreSQL walkthrough](./postgresql#expiry-and-delivery) for retry and delivery limits.
