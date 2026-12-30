# TypeScript integration with Angular

Generate a class for each public command name at build time. The Angular
service takes a command instance and an optional options object. The first
call below needs no string identifier or retry metadata.

```ts
const cmd = new CreateUser();
cmd.name = 'Toto';

this.commands.execute(cmd).subscribe(userId => {
    console.log(userId?.value);
});
```

The editor completes the payload fields and infers the result from the command.
The example targets Angular 21 and uses Angular's `HttpClient` and RxJS.
It is a source example you can adapt in your application.

## Generate the classes

From the repository root, start the Spring demo with [OpenAPI](./openapi) enabled.

```bash
mvn -pl examples/spring-demo -am package
java -jar examples/spring-demo/target/spring-demo-*-exec.jar --commandkit.web.openapi.enabled=true
```

In another terminal, use Node.js 24 and run the following from the repository root.

```bash
cd examples/angular
npm ci
npm run generate
npm test
```

The generator reads `http://localhost:8080/api/commands/openapi.json`.
For a different server or route, pass the document URL after `--`.

```bash
npm run generate -- http://localhost:8080/orders/commands/openapi.json
```

The tests target the bundled demo. Adapt them for a different contract.
Regenerate when the backend changes. Use a trusted document at build time.
The browser only needs the POST endpoint at runtime.

## Use it in an Angular app

Copy `command.service.ts` and the generated `commands.ts` and `schema.ts`
files into your app, keeping both generated files in a sibling `generated/`
directory. Register `provideHttpClient()` in your application providers.
The service posts to the path from the contract on the current origin.
Configure a development proxy for `/api` if Spring runs on a different port.

```ts
import { Component, inject } from '@angular/core';
import { CommandService } from './command.service';
import { CreateUser } from './generated/commands';

@Component({
    selector: 'app-create-user',
    template: '<button (click)="create()">Create user</button>'
})
export class CreateUserComponent {
    private readonly commands = inject(CommandService);

    create() {
        const cmd = new CreateUser();
        cmd.name = 'Toto';
        this.commands.execute(cmd).subscribe(id => console.log(id?.value));
    }
}
```

## Retry one user action

Create the key once per user intent. Keep the payload unchanged and reuse
that key on retries. Generate a new key for the next operation.

```ts
const options = { idempotencyKey: crypto.randomUUID() };
const request = this.commands.execute(cmd, options);
request.subscribe(id => console.log(id?.value));
```

Angular sends a new HTTP request for each subscription. Reusing the same
key lets the server replay the original result. A changed payload can
produce HTTP 409. The client never generates a key silently.

| Option | Wire representation |
| --- | --- |
| `idempotencyKey` | `idempotencyId` in the envelope, outside `data` |
| `correlationId` | `Correlation-Id` header for tracing |

Both values are UUID strings. The generated policy makes the key optional,
required or unavailable. The service returns the response body. An empty
204 produces `null`. For HTTP 200 the generated result allows `null` alongside
the declared value. Angular parses a JSON `null` as `null`. Regenerate the client
after migrating to `Command<Void>`. A command property named `idempotencyId`
stays inside `data`. Pass `options.idempotencyKey` separately to request replay.
HTTP failures use Angular's error channel. See
[problem responses](./http#migrating-from-0-5-x).

## Handle validation feedback

When the server enables [validation feedback](./http#validation-feedback), translate
known codes in the client. Keep a generic fallback for malformed requests and
unknown codes. For example, an Angular component can show an error for `name`.

<<< ../../examples/angular/validation.ts

Pass the function to your subscription's error handler, for example
`error: (response: HttpErrorResponse) => this.message = validationMessage(response)`.

## Why minification works

The generator records the exact wire name under a symbol on each instance.
The service reads that symbol to build the envelope. JSON serialization skips
symbol keys. The service never inspects `constructor.name`. For example,
`new CreateUserV1()` sends the alias `CreateUser.v1`, while
`new CreateUser()` sends `CreateUser`. Both share a replay identity in the demo.

<<< ../../examples/angular/example.ts

### Service implementation

<<< ../../examples/angular/command.service.ts

### Generator limits

The [generator](https://github.com/fahrenheit9/command-kit/blob/main/examples/angular/generate.mjs)
combines `openapi-typescript` with the discriminator and Command Kit's
`x-result-schema` extension. Component numbers stay inside generated files.
Names must map to distinct TypeScript class identifiers. The generator stops
on collisions. Classes have no runtime validation and start with no payload
values. Assign all required fields before execution. An IDE cannot infer
business validation rules that are absent from the schema.
