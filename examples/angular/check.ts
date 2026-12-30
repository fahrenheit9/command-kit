import '@angular/compiler';
import assert from 'node:assert/strict';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injector, runInInjectionContext } from '@angular/core';
import { firstValueFrom, of } from 'rxjs';
import { validationMessage } from './validation';
import { COMMAND_BASE_URL, CommandService } from './command.service';
import { CreateUser, CreateUserV1, DeleteUser } from './generated/commands';

const COMMANDS_PATH = '/commands';
const DEMO_CONTEXT = '/api';
const PROXY_BASE = 'https://example.org/shop';

const requests: { path: string; body: unknown; options: { headers: Record<string, string> } }[] = [];
const http = {
    post(path: string, body: { type: string }, options: unknown) {
        requests.push(JSON.parse(JSON.stringify({ path, body, options })));
        if (body.type === 'DeleteUser') {
            return of(null);
        }
        return of({ value: 'user-id' });
    }
};
const injector = Injector.create({ providers: [{ provide: HttpClient, useValue: http }] });
const service = runInInjectionContext(injector, () => new CommandService());
const cmd = new CreateUser();
cmd.name = 'Toto';

const result: { value?: string } | null = await firstValueFrom(service.execute(cmd));
assert.equal(result?.value, 'user-id');
assert.equal(requests[0].path, DEMO_CONTEXT + COMMANDS_PATH);
assert.deepEqual(requests[0].body, { type: 'CreateUser', data: { name: 'Toto' } });

const alias = new CreateUserV1();
alias.name = 'Toto';
const idempotencyKey = crypto.randomUUID();
const correlationId = crypto.randomUUID();

await firstValueFrom(service.execute(alias, { idempotencyKey, correlationId }));
assert.deepEqual(requests[1].body, {
    type: 'CreateUser.v1', data: { name: 'Toto' }, idempotencyId: idempotencyKey
});
assert.equal(requests[1].options.headers['Correlation-Id'], correlationId);

const remove = new DeleteUser();
remove.id = { value: crypto.randomUUID() };
const deleted: null = await firstValueFrom(service.execute(remove));
assert.equal(deleted, null);

const proxy = Injector.create({ parent: injector, providers: [
    { provide: COMMAND_BASE_URL, useValue: PROXY_BASE + '/' }
] });
const overridden = runInInjectionContext(proxy, () => new CommandService());
await firstValueFrom(overridden.execute(cmd));
assert.equal(requests[3].path, PROXY_BASE + COMMANDS_PATH);

const invalid = new HttpErrorResponse({
    status: 400,
    error: { errors: [{ field: 'name', code: 'NotBlank' }] }
});
assert.equal(validationMessage(invalid), 'Enter a name.');
assert.equal(validationMessage(new HttpErrorResponse({
    status: 400, error: { code: 'user_exists' }
})), 'This user already exists.');
assert.equal(validationMessage(new HttpErrorResponse({
    status: 400, error: { detail: 'private' }
})), 'Could not submit the command.');
