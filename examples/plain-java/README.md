# Plain Java

[PlainJavaDemo](src/main/java/ovh/fahrenheit/commandkit/plain/PlainJavaDemo.java)
uses only the JDK and `command-core`. It validates a greeting request, dispatches
it for a String and passes the result to a void handler.

From the repository root on Linux or macOS run

```sh
mvn -pl examples/plain-java -am package
java -cp "examples/plain-java/target/classes:command-core/target/classes" ovh.fahrenheit.commandkit.plain.PlainJavaDemo
```

Use a semicolon between classpath entries on Windows. The program prints `Hello, Ada!`.
