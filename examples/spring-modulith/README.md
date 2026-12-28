# Spring Modulith and simple CQRS

Create a user, read their public view and place an order. This non-web Spring Boot
application uses the existing starter and an in-memory H2 database. Run from the
repository root with Java 21+ and Maven 3.9+.

```sh
mvn -pl examples/spring-modulith -am verify
java -jar examples/spring-modulith/target/spring-modulith-*.jar
```

Look for `Created order <uuid> for Ada`. The process exits and drops the data.

Each module uses an onion architecture. The `domain` package contains business
types, including `Order` and `OrderId` together in `order.domain`. The `application`
package defines handlers, commands and repository interfaces. The `infrastructure`
package supplies JDBC adapters and wiring. [ArchUnit](src/test/java/ovh/fahrenheit/commandkit/modular/OnionArchitectureTest.java)
checks the dependency direction and limits domain exports to `UserId` and `OrderId`.
Both records declare their own `identity` interface. Only the public query contracts
share a package-level `queries` interface.

- [User](src/main/java/ovh/fahrenheit/commandkit/modular/user) exposes a command,
  identity, read interface and view. Its internal repository implements the query.
- [Order](src/main/java/ovh/fahrenheit/commandkit/modular/order) uses only the
  user module's public contracts. The handler opens a transaction,
  `OrderService` creates the order for an existing user and `JdbcOrderRepository`
  saves the order and its outbox entry together. External delivery is outside this example.
- [Tests](src/test/java/ovh/fahrenheit/commandkit/modular/ModularDemoTest.java)
  verify module boundaries, dispatch, reads, unknown users and rollback after
  an injected outbox failure.

See the [guide](../../docs/guide/modulith.md) for consistency and global bus risks.
The example stays outside Maven Central.
