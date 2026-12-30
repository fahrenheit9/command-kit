# Spring MVC demo

The Boot starter creates the local bus and gateway. It also registers the
[web module](../../command-spring-web/README.md) decoder and controller when
`commandkit.web.enabled=true` in
[application.properties](src/main/resources/application.properties).

The demo includes [command-spring-openapi](../../command-spring-openapi/README.md).
Pass `--commandkit.web.openapi.enabled=true` to serve `GET /api/commands/openapi.json`.

Run the [quick start](../../README.md#try-it-locally) from the repository root.
The demo uses `server.servlet.context-path=/api` with the default `/commands` route.
The demo accepts four commands at `POST /api/commands`. Creation and registration return
the user ID with HTTP 200. Rename and delete return HTTP 204. Use `GET /api/users` to see the business state.

| Command | Data | Handler result |
| --- | --- | --- |
| CreateUser | `{"name":"Ada"}` | `UserId` |
| RegisterUser | `{"name":"Ada","email":"ada@example.com"}` | `UserId` |
| RenameUser | `{"id":{"value":"<user UUID>"},"name":"Grace"}` | `void` |
| DeleteUser | `{"id":{"value":"<user UUID>"}}` | `void` |

The demo marks `EmailAlreadyUsedException` and `UserNotFoundException` with
`BusinessFailure`. Both produce the `business` submission outcome when observed.
The existing MVC advice still returns HTTP 409 for a duplicate email and HTTP 404
for a missing user. The PostgreSQL demo shares these exceptions.
See [classification and overrides](../../docs/guide/audit.md#classify-failures).

The anonymous demo uses a global namespace. The same store supports isolated
keys when the host configures a resolver. [ScopedReplayTest](src/test/java/ovh/fahrenheit/commandkit/example/ScopedReplayTest.java)
shows how a host metadata provider reads the current server principal.
A separate scope resolver uses the resulting attribute to isolate retries
when two users supply the same UUID.

The store reserves the scope and key before invoking the handler. A nested
command that tries to reuse the same pair while the first call is running
raises `IllegalStateException`. If the handler fails, the reservation is
released for a later retry. The demo cannot roll back business writes.

## Try a replay

Run this request twice, then list the users. On the second call, change
`"type":"CreateUser"` to `"type":"CreateUser.v1"` and keep the same key.
The alias preserves the original `CreateUser` receipt.
See [version migration](../../docs/guide/http.md#migrating-existing-clients).

```sh
curl -i -X POST http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}'
curl http://localhost:8080/api/users
```

Both responses contain the same user ID and `Command-Id`. On replay the
`Idempotency-Replayed` header is true. Omit `idempotencyId` to bypass the store.
Copy the UUID from the response's `value` into the next request.

```sh
curl -i -X POST http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"RenameUser","data":{"id":{"value":"<user UUID>"},"name":"Grace"},"idempotencyId":"ae3447dd-8e02-4ee6-90dc-ed86f8e43711"}'
```

Use a fresh retry key for each new intent. Reusing one for another command or
payload returns 409. Unknown users produce 404. Invalid payloads produce 400.

## Where the data lives

[CommandConfiguration](src/main/java/ovh/fahrenheit/commandkit/example/configuration/CommandConfiguration.java)
registers all four commands, their handlers, the validator, interceptor and web layer.
[InMemoryConfiguration](src/main/java/ovh/fahrenheit/commandkit/example/configuration/InMemoryConfiguration.java)
supplies the in-memory user repository, execution store and ephemeral fingerprint key.

Maven builds a regular JAR for the [PostgreSQL example](../spring-postgresql/README.md)
and an executable `-exec.jar` for this in-memory application. Both use the same
[UserApplicationService](src/main/java/ovh/fahrenheit/commandkit/example/user/UserApplicationService.java)
and expose the same HTTP API.

A synchronized method checks a process-local HashMap keyed by the client retry key.
Each successful entry retains comparison metadata, a receipt and a result (null for void).
A replay returns the original business result without running the handler. Exceptions leave
no new entry. Deleting a user leaves the replay history intact, including previous names.

There is no expiration or size limit. Restarting clears both maps. Separate instances
do not share data. The demo serializes executions and provides no transactional rollback.
A production application must define retention and key scope and commit business changes,
receipts and results atomically in durable storage.

## Log command types

[ExampleCommandInterceptor](src/main/java/ovh/fahrenheit/commandkit/example/infrastructure/ExampleCommandInterceptor.java)
is registered as a Spring bean in `CommandConfiguration`. The scanner adds it to the
bus automatically. It logs the Java command type at INFO, then calls `chain.proceed()`
to run validation and the handler. The log contains no payload or retry key.

Submitting the same creation request twice produces one interceptor message,
`Dispatching command type=CreateUserCommand`. The replay returns the stored result
before entering the bus. A validation failure can still produce a message because
the interceptor runs before validation.

## Validate a registration in memory

Try registering a user.

```sh
curl -i -X POST http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"RegisterUser","data":{"name":"Ada","email":"ada@example.com"},"idempotencyId":"33485a1a-274a-4a14-87aa-14aacbc10361"}'
```

- The first request returns HTTP 200. Repeating it with the same key returns the
  original user ID and skips validation.
- Change only the last digit of the key to `2` and submit again. The new registration
  returns HTTP 409 because the email is already in use.
- A malformed address such as `invalid` returns HTTP 400.

[RegisterUserValidator](src/main/java/ovh/fahrenheit/commandkit/example/user/RegisterUserValidator.java)
is a Spring bean that targets only `RegisterUserCommand`. The command trims and lowercases
the address. Before the handler runs, the validator calls `UserRepository.findByEmail`.
[InMemoryUserRepository](src/main/java/ovh/fahrenheit/commandkit/example/infrastructure/InMemoryUserRepository.java)
scans the map for a matching email. Registration checks again under the same lock
as the write to prevent concurrent duplicates.

`CreateUser` still creates a user without an email. The public user list omits email
addresses. The in-memory replay store retains an HMAC fingerprint, command class,
receipt and result. The demo discards its random key together with the store
at shutdown. Durable deployments must share a stable host-managed secret
across replicas and restarts.
