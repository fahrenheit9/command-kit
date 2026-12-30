import '@angular/compiler';
import assert from 'node:assert/strict';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injector, runInInjectionContext } from '@angular/core';
import { firstValueFrom, from } from 'rxjs';
import { CommandService } from './command.service';
import { CreateUser } from './generated/commands';

const [origin, expected] = process.argv.slice(2);

// Node has no browser origin. Resolve relative requests before sending them to the live demo.
const http = new HttpClient({
    handle(request) {
        const url = new URL(request.urlWithParams, origin);
        assert.equal(url.href, origin + expected);
        return from(fetch(url, {
            method: request.method,
            headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
            body: JSON.stringify(request.body)
        }).then(async response => {
            assert.equal(response.status, 200);
            return new HttpResponse({ body: await response.json() });
        }));
    }
});

const injector = Injector.create({ providers: [{ provide: HttpClient, useValue: http }] });
const service = runInInjectionContext(injector, () => new CommandService());
const command = new CreateUser();
command.name = 'Ada';
const result = await firstValueFrom(service.execute(command));
assert.ok(result?.value);
console.log('Verified POST', expected);
