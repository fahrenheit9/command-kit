# How a command runs

**Business payload** — Commands carry business data. Retry keys and transport details stay outside the domain.

**Typed execution** — Annotated methods are discovered at startup. Invalid signatures and duplicate mappings fail early.

**Host-owned persistence** — Your execution store commits the receipt and business result atomically. Choose your own schema and database.

## HTTP request flow

1. HTTP envelope
1. Strict decoder
1. Authorization
1. Gateway policy + optional store
1. Pipeline + handler
1. Business result

The gateway routes keyed requests through the store. Local dispatch starts at the pipeline. A replay returns the original result without entering the pipeline again.

[Follow the sequence diagrams](./sequences).
