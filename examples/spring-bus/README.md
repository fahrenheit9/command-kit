# Spring Boot without HTTP

[LocalBusDemo](src/main/java/ovh/fahrenheit/commandkit/local/LocalBusDemo.java)
uses only `command-spring-starter` as its application dependency. Spring discovers
the service, the starter provides the bus and the program prints `Hello, Ada!`
before closing the context. No HTTP server starts.

Run from the root.

```sh
mvn -pl examples/spring-bus -am package
java -jar examples/spring-bus/target/spring-bus-*.jar
```
