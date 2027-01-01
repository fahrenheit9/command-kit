# ADR 0001 — Keep Command Kit small and focused on commands

**Status** · Accepted

## Context

An application service already knows how to perform a business operation.
The recurring work is getting a command to the right method, validating its
input and returning its result. A team should be able to adopt that much of
Command Kit without reorganizing how it reads data, stores state or publishes
events.

## Decision

Keep the shortest path short. A Java application can define a command,
register a handler and dispatch it in process. That path requires no
configuration files, container, web endpoint, database or broker.

Keep the production code in `command-core` dependent only on the JDK.
Keep Spring discovery and proxy handling in `command-spring`. Starting with
0.4.0, [command-spring-web](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring-web/README.md) contains MVC
and Jackson support so local applications can omit the HTTP classes.
Spring Boot may supply defaults for these components. The same dispatch
rules apply with or without Spring.

Add an extension point when applications have a concrete reason to vary
behavior. Prefer a small Java contract with a sensible default. A Spring
application should be able to supply its own implementation as a bean.
Keep application-specific choices out of the default configuration.

The library covers commands only. Query buses, event sourcing, projections,
event distribution and read models are outside its scope. Applications can
use any of them independently.

## Consequences

A command may return a useful result, such as the ID of a newly created
account. Reading that account later belongs to the application's read path.

When considering a feature, ask whether it helps execute a command, whether
a host can already implement it through an existing contract, and what a
caller who never uses it would have to configure or learn. For example,
a host can add timing through an interceptor. That use case alone does
not justify a metrics dependency or a set of provider switches in the core.
