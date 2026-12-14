# ADR 0002 — Keep business commands payload-only

**Status** · Accepted

## Context

A client might retry a request to credit an account after losing the
response. It might also intentionally credit the same amount twice.
The account ID and amount alone cannot distinguish those cases.

## Decision

Keep the business inputs in the command. Carry submission and execution
details separately.

| Value | Meaning in the credit example | Owner |
| --- | --- | --- |
| Account ID | Which account receives the credit | Domain |
| `IdempotencyKey` | Which attempts represent the same intended credit | Client |
| `CommandId` | Which execution produced the receipt | Server |

The handler accepts the business command and returns its declared business
result. The gateway handles the key and receipt. A replay returns the
original receipt, including its command ID.

## Consequences

The same command works locally and over HTTP. A domain identifier belongs
in the payload when the operation needs it. A retry key, HTTP header or
server receipt does not.

Using the account ID as a retry key would suppress later legitimate credits.
Generating a new retry key for each attempt would lose the link between
retries. Neither identity can be inferred from payload equality.
