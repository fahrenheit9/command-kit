import { HttpClient } from '@angular/common/http';
import { inject, Injectable, InjectionToken } from '@angular/core';
import type { Observable } from 'rxjs';
import { commandBasePath, commandPath, commandType } from './generated/commands';
import type { command as Command, results as Results, retryPolicy as RetryPolicy } from './generated/commands';

/** Replace the deployment prefix, keeping the command route from OpenAPI. */
export const COMMAND_BASE_URL = new InjectionToken<string>('Command base URL');

type Options = { correlationId?: string };
type Result<C extends Command> = Results[C[typeof commandType]];
type Arguments = {
    disabled: [options?: Options];
    optional: [options?: Options & { idempotencyKey?: string }];
    required: [options: Options & { idempotencyKey: string }];
};

@Injectable({ providedIn: 'root' })
export class CommandService {
    private readonly http = inject(HttpClient);

    private readonly base = inject(COMMAND_BASE_URL, { optional: true }) ?? commandBasePath;

    private readonly endpoint = this.base.replace(/\/+$/, '') + commandPath;

    execute<C extends Command>(cmd: C, ...[options]: Arguments[RetryPolicy]): Observable<Result<C>> {
        const { correlationId, idempotencyKey }: Options & { idempotencyKey?: string } = options ?? {};

        return this.http.post<Result<C>>(this.endpoint, {
            type: cmd[commandType],
            data: cmd,
            idempotencyId: idempotencyKey
        }, {
            headers: {
                Accept: 'application/json',
                ...(correlationId ? { 'Correlation-Id': correlationId } : {})
            }
        });
    }
}
